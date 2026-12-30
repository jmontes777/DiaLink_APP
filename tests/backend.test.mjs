import assert from 'node:assert/strict';
import { createHmac, randomUUID } from 'node:crypto';
import { readFileSync } from 'node:fs';
import { createRequire } from 'node:module';
import { parseEnv } from 'node:util';
import { after, before, test } from 'node:test';
import { initializeTestEnvironment } from '@firebase/rules-unit-testing';
import {
  collection, deleteDoc, doc, getDocFromServer, getDocsFromServer,
  serverTimestamp, setDoc, setLogLevel, Timestamp, updateDoc,
} from 'firebase/firestore';

const projectId = 'demo-dialink';
assert.equal(process.env.GCLOUD_PROJECT, projectId);
assert.equal(process.env.FIREBASE_AUTH_EMULATOR_HOST, '127.0.0.1:9099');
assert.equal(process.env.FIRESTORE_EMULATOR_HOST, '127.0.0.1:8080');
const endpoint = 'http://127.0.0.1:5001/demo-dialink/us-central1/';
const fromFunctions = createRequire(new URL('../functions/index.js', import.meta.url));
const { initializeApp, deleteApp } = fromFunctions('firebase-admin/app');
const { getAuth } = fromFunctions('firebase-admin/auth');
const { getFirestore, Timestamp: AdminTimestamp } = fromFunctions('firebase-admin/firestore');
const { redeemCode } = fromFunctions('./redemption');
const { inviteProfessional } = fromFunctions('./inviteProfessional');
const adminApp = initializeApp({ projectId });
const adminDb = getFirestore();
const auth = getAuth();
const keys = parseEnv(readFileSync('functions/.env.local', 'utf8'));
process.env.IDENTITY_KEY = keys.IDENTITY_KEY;
process.env.CODE_KEY = keys.CODE_KEY;
let environment;
let session;

before(async () => {
  setLogLevel('silent');
  environment = await initializeTestEnvironment({
    projectId, firestore: { host: '127.0.0.1', port: 8080 },
  });
  // Obtener un token del emulador de Auth sin guardar credenciales.
  const result = await fetch('http://127.0.0.1:9099/identitytoolkit.googleapis.com/v1/accounts:signUp?key=demo-dialink', {
    method: 'POST', headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ email: 'professional@example.invalid', password: randomUUID(), returnSecureToken: true }),
  });
  assert.equal(result.status, 200);
  session = await result.json();
});
after(async () => environment?.cleanup());
after(async () => deleteApp(adminApp));

function post(operation, body, token = session.idToken) {
  return fetch(endpoint + operation, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', ...(token && { Authorization: 'Bearer ' + token }) },
    body: JSON.stringify(body),
  });
}

function checkSession(token) {
  // Los datos que envía el cliente no deben decidir la autorización.
  return post('checkProfessionalSession', { role: 'NEPHROLOGIST', active: true, uid: 'other' }, token || null);
}

test('rechaza solicitudes sin token, con token inválido o sin perfil', async () => {
  assert.equal((await checkSession()).status, 401);
  assert.equal((await checkSession('invalid')).status, 401);
  assert.equal((await checkSession(session.idToken)).status, 403);
});

test('relee el perfil en cada petición y solo admite profesionales activos', async () => {
  for (const [role, active, status] of [
    ['NEPHROLOGIST', true, 200], ['NURSE', true, 200], ['NURSE', false, 403],
    ['NEPHROLOGIST', 'true', 403], ['PATIENT', true, 403], ['UNKNOWN', true, 403],
  ]) {
    await environment.withSecurityRulesDisabled(async context => {
      await setDoc(doc(context.firestore(), 'users', session.localId), { role, active });
    });
    const response = await checkSession(session.idToken);
    assert.equal(response.status, status, role);
    if (status === 200) assert.deepEqual(await response.json(), { role });
  }
});

const admission = {
  requestId: randomUUID(), name: 'Ana', surname: 'Prueba', documentNumber: '00000000T',
  birthDate: '2000-02-29', email: 'Ana@Example.invalid', phone: '+34 000 000 000', nurseId: 'assigned',
};

function create(changes = {}) {
  return post('createPreAdmission', { ...admission, ...changes });
}

test('solo nefrología activa puede consultar, crear prealtas o regenerar códigos', async () => {
  for (const [role, active] of [['NURSE', true], ['PATIENT', true], ['NEPHROLOGIST', false], ['NEPHROLOGIST', 'true']]) {
    await environment.withSecurityRulesDisabled(async context => {
      await setDoc(doc(context.firestore(), 'users', session.localId), { role, active });
    });
    assert.equal((await post('listNurses', {})).status, 403);
    assert.equal((await create()).status, 403);
    assert.equal((await post('listPendingPatients', {})).status, 403);
    assert.equal((await post('regenerateCode', {})).status, 403);
  }
  await environment.withSecurityRulesDisabled(async context => {
    const db = context.firestore();
    await setDoc(doc(db, 'users', session.localId), { role: 'NEPHROLOGIST', active: true });
    await setDoc(doc(db, 'users', 'assigned'), {
      role: 'NURSE', active: true, name: 'Marta', surname: 'Prueba', email: 'private@example.invalid',
    });
    await setDoc(doc(db, 'users', 'inactive'), { role: 'NURSE', active: false });
    await setDoc(doc(db, 'patients', 'legacy'), { email: 'Legacy@example.invalid', accountActivated: true });
  });
  const result = await post('listNurses', {});
  assert.equal(result.status, 200);
  assert.deepEqual(await result.json(), { nurses: [{ id: 'assigned', name: 'Marta Prueba' }] });
});

test('valida campos, fecha real, letra y asignación sin aceptar un responsable del cliente', async () => {
  for (const changes of [
    { name: ' ' }, { surname: 3 }, { email: 'invalid' }, { phone: 'texto' },
    { documentNumber: '00000000R' }, { birthDate: '2001-02-29' }, { birthDate: '2999-01-01' },
    { nurseId: 'inactive' }, { nurseId: 'missing' }, { nurseId: session.localId },
    { nurseId: 'a/b/c' }, { requestId: '' }, { nephrologistId: 'other' },
  ]) {
    assert.equal((await create(changes)).status, 400, Object.keys(changes)[0]);
  }
  for (const email of ['professional@example.invalid', 'legacy@example.invalid']) {
    assert.equal((await create({ email })).status, 409);
  }
});

let patientId;
let firstCode;
test('dos envíos simultáneos de la misma prealta emiten un solo código y el reintento no lo revela', async () => {
  const responses = await Promise.all([create(), create()]);
  assert.deepEqual(responses.map(r => r.status).sort(), [200, 201]);
  const created = responses.find(r => r.status === 201);
  assert.equal(created.headers.get('cache-control'), 'no-store');
  const result = await created.json();
  patientId = result.patientId;
  const code = result.code.replaceAll('-', '');
  firstCode = code;
  assert.ok(/^[0-9A-HJKMNP-TV-Z]{26}$/.test(code));
  const repeated = { patientId, alreadyCreated: true };
  assert.deepEqual(await responses.find(r => r.status === 200).json(), repeated);
  assert.deepEqual(await (await create()).json(), repeated);
  assert.equal((await create({ name: 'Otra' })).status, 409);

  await environment.withSecurityRulesDisabled(async context => {
    const db = context.firestore();
    const patients = await getDocsFromServer(collection(db, 'patients'));
    const records = await getDocsFromServer(collection(db, 'activations'));
    assert.equal(patients.size, 2);
    assert.equal(records.size, 4);
    const file = patients.docs.find(row => row.id === patientId).data();
    assert.equal(file.accountActivated, false);
    assert.equal(file.uid, null);
    assert.equal(file.nephrologistId, session.localId);
    assert.equal(file.nurseId, admission.nurseId);
    assert.equal(file.birthDate.toDate().toISOString(), '2000-02-29T00:00:00.000Z');
    assert.equal(file.email, 'ana@example.invalid');
    for (const prefix of ['dni_', 'email_', 'request_']) {
      assert.equal(records.docs.find(row => row.id.startsWith(prefix)).data().patientId, patientId);
    }
    const activation = records.docs.find(row => row.id === 'patient_' + patientId).data();
    assert.equal(activation.state, 'ISSUED');
    assert.equal(activation.issuedBy, session.localId);
    assert.equal(activation.expiresAt.toMillis() - activation.issuedAt.toMillis(), 48 * 3600000);
    assert.equal(activation.expiresAt.toMillis(), Date.parse(result.expiresAt));
    const expected = createHmac('sha256', Buffer.from(keys.CODE_KEY, 'hex'))
      .update(JSON.stringify([patientId, 1, code])).digest('hex');
    assert.ok(activation.codeMac === expected);
    const saved = JSON.stringify([...patients.docs, ...records.docs].map(row => [row.id, row.data()]));
    for (const secret of [admission.documentNumber, code, result.code]) assert.ok(!saved.includes(secret));
  });
});

test('rechaza reservas duplicadas y dos solicitudes distintas no pueden reservar el mismo NIE', async () => {
  assert.equal((await create({ requestId: randomUUID(), documentNumber: '00000000-t', email: 'new@example.invalid' })).status, 409);
  assert.equal((await create({ requestId: randomUUID(), documentNumber: '00000001R', email: ' ANA@example.invalid ' })).status, 409);
  const results = await Promise.all(['one', 'two'].map(value => create({
    requestId: randomUUID(), documentNumber: 'X0000002W', email: value + '@example.invalid',
  })));
  assert.deepEqual(results.map(r => r.status).sort(), [201, 409]);
  const byEmail = await Promise.all(['00000003A', '00000004G'].map(documentNumber => create({
    requestId: randomUUID(), documentNumber, email: 'same@example.invalid',
  })));
  assert.deepEqual(byEmail.map(r => r.status).sort(), [201, 409]);
  await environment.withSecurityRulesDisabled(async context => {
    const db = context.firestore();
    assert.equal((await getDocsFromServer(collection(db, 'patients'))).size, 4);
    assert.equal((await getDocsFromServer(collection(db, 'activations'))).size, 12);
  });
});

test('activations es privada para todos los clientes', async () => {
  const roles = ['PATIENT', 'NURSE', 'NEPHROLOGIST'];
  await environment.withSecurityRulesDisabled(async context => {
    const db = context.firestore();
    for (const role of roles) {
      await setDoc(doc(db, 'users', role), { role, active: true });
    }
  });
  for (const role of [null, ...roles]) {
    const client = role ? environment.authenticatedContext(role) : environment.unauthenticatedContext();
    const db = client.firestore();
    if (role) assert.ok((await getDocFromServer(doc(db, 'users', role))).exists());
    const existing = doc(db, 'activations', 'patient_' + patientId);
    const denied = { code: 'permission-denied' };
    await assert.rejects(getDocFromServer(existing), denied);
    await assert.rejects(getDocsFromServer(collection(db, 'activations')), denied);
    await assert.rejects(setDoc(doc(db, 'activations', 'new'), { state: 'ISSUED' }), denied);
    await assert.rejects(updateDoc(existing, { state: 'COMPLETED' }), denied);
    await assert.rejects(deleteDoc(existing), denied);
  }
});

async function pendingPatients() {
  const response = await post('listPendingPatients', {});
  assert.equal(response.status, 200);
  const { patients } = await response.json();
  for (const row of patients) {
    assert.deepEqual(Object.keys(row).sort(), ['expiresAt', 'name', 'patientId', 'status', 'surname', 'version']);
  }
  return patients;
}

function regenerate(version, requestId = randomUUID(), id = patientId) {
  return post('regenerateCode', { patientId: id, version, requestId });
}

test('el listado distingue los estados y excluye fichas ajenas, activas o sin prealta válida', async () => {
  assert.equal((await post('listPendingPatients', {}, null)).status, 401);
  assert.equal((await post('regenerateCode', {}, null)).status, 401);
  await environment.withSecurityRulesDisabled(async context => {
    const db = context.firestore();
    const original = (await getDocFromServer(doc(db, 'activations', 'patient_' + patientId))).data();
    for (const [id, state] of [
      ['expired', 'ISSUED'], ['link', 'LINKING'], ['verify', 'AWAITING_EMAIL'],
      ['foreign', 'ISSUED'], ['active', 'ISSUED'], ['bound', 'ISSUED'],
      ['partial', 'ISSUED'], ['done', 'COMPLETED'], ['unknown', 'OTHER'], ['old', null],
    ]) {
      await setDoc(doc(db, 'patients', id), {
        nephrologistId: id === 'foreign' ? 'other' : session.localId, name: 'Persona', surname: 'Ficticia',
        accountActivated: id === 'active', uid: id === 'bound' ? 'linked' : null,
      });
      if (!state) continue;
      const record = { ...original, patientId: id, state };
      if (id === 'expired') record.expiresAt = Timestamp.fromMillis(Date.now() - 1);
      if (id === 'partial') record.consumedAt = Timestamp.now();
      if (state !== 'ISSUED') delete record.codeMac;
      await setDoc(doc(db, 'activations', 'patient_' + id), record);
    }
  });
  const rows = await pendingPatients();
  assert.equal(rows.length, 6);
  const status = id => rows.find(row => row.patientId === id)?.status;
  assert.equal(status(patientId), 'VALID');
  assert.equal(status('expired'), 'EXPIRED');
  assert.equal(status('link'), 'LINKING');
  assert.equal(status('verify'), 'AWAITING_EMAIL');
  assert.equal(rows.find(row => row.patientId === 'verify').expiresAt, null);
  assert.equal((await regenerate(1, randomUUID(), 'foreign')).status, 403);
  for (const id of ['active', 'bound', 'link', 'verify', 'partial', 'done', 'unknown', 'old']) {
    assert.equal((await regenerate(1, randomUUID(), id)).status, 409, id);
  }
  assert.equal((await regenerate(0)).status, 400);
  assert.equal((await regenerate(1, randomUUID(), 'a/b/c')).status, 400);
});

test('una carrera regenera una sola vez, invalida el código anterior y protege el nuevo', async () => {
  const requestId = randomUUID();
  const pair = await Promise.all([regenerate(1, requestId), regenerate(1, requestId)]);
  assert.deepEqual(pair.map(r => r.status).sort(), [200, 201]);
  const success = pair.find(r => r.status === 201);
  assert.equal(success.headers.get('cache-control'), 'no-store');
  const result = await success.json();
  assert.deepEqual(Object.keys(result).sort(), ['code', 'expiresAt', 'patientId', 'version']);
  assert.equal(result.version, 2);
  const code = result.code.replaceAll('-', '');
  assert.ok(code !== firstCode);
  const repeat = { patientId, version: 2, alreadyRegenerated: true };
  assert.deepEqual(await pair.find(r => r.status === 200).json(), repeat);
  assert.deepEqual(await (await regenerate(1, requestId)).json(), repeat);
  assert.equal((await regenerate(2, requestId)).status, 409);
  assert.equal((await regenerate(1)).status, 409);
  await environment.withSecurityRulesDisabled(async context => {
    const db = context.firestore();
    const records = await getDocsFromServer(collection(db, 'activations'));
    const record = records.docs.find(row => row.id === 'patient_' + patientId).data();
    assert.equal(record.version, 2);
    assert.equal(record.expiresAt.toMillis() - record.issuedAt.toMillis(), 48 * 3600000);
    assert.equal(record.expiresAt.toMillis(), Date.parse(result.expiresAt));
    const verifier = (version, value) => createHmac('sha256', Buffer.from(keys.CODE_KEY, 'hex'))
      .update(JSON.stringify([patientId, version, value])).digest('hex');
    assert.ok(record.codeMac === verifier(2, code));
    assert.ok(record.codeMac !== verifier(1, firstCode) && record.codeMac !== verifier(2, firstCode));
    const saved = JSON.stringify(records.docs.map(row => row.data()));
    assert.ok(!saved.includes(code) && !saved.includes(result.code));
  });
  const race = await Promise.all([regenerate(2), regenerate(2)]);
  assert.deepEqual(race.map(r => r.status).sort(), [201, 409]);
  assert.equal((await regenerate(1, requestId)).status, 409);
});

test('limita por ficha, admite códigos caducados y revoca el acceso tras reasignar', async () => {
  const requestId = randomUUID();
  assert.equal((await regenerate(3, requestId)).status, 201);
  assert.equal((await regenerate(4)).status, 429);
  assert.equal((await regenerate(3, requestId)).status, 200);
  assert.equal((await regenerate(1, randomUUID(), 'expired')).status, 201);
  const rows = await pendingPatients();
  assert.equal(rows.find(row => row.patientId === 'expired').status, 'VALID');
  assert.equal(rows.find(row => row.patientId === patientId).version, 4);
  await environment.withSecurityRulesDisabled(async context => {
    await updateDoc(doc(context.firestore(), 'activations', 'patient_' + patientId), {
      regeneratedAt: [Timestamp.fromMillis(Date.now() - 3600001), Timestamp.now(), Timestamp.now()],
      failedAttempts: 2,
    });
  });
  assert.equal((await regenerate(4)).status, 201);
  await environment.withSecurityRulesDisabled(async context => {
    const db = context.firestore();
    const record = await getDocFromServer(doc(db, 'activations', 'patient_' + patientId));
    assert.equal(record.get('failedAttempts'), 2);
    assert.equal(record.get('regeneratedAt').length, 3);
    await updateDoc(doc(db, 'patients', patientId), { nephrologistId: 'other' });
  });
  assert.equal((await regenerate(5)).status, 403);
  assert.ok(!(await pendingPatients()).some(row => row.patientId === patientId));
});

async function newAdmission(number) {
  const documentNumber = 'X' + String(number).padStart(7, '0') + 'TRWAGMYFPDXBNJZSQVHLCKE'[number % 23];
  const email = 'patient' + number + '@example.invalid';
  const response = await create({ documentNumber, email, requestId: randomUUID() });
  assert.equal(response.status, 201);
  const { patientId: id, code } = await response.json();
  return {
    id, email, body: { documentNumber, code, password: randomUUID() },
    file: adminDb.doc('patients/' + id), record: adminDb.doc('activations/patient_' + id),
  };
}

function redeem(body) {
  return post('redeemCode', body, null);
}

async function deniedRedemption(body, send = redeem) {
  const response = await send(body);
  assert.equal(response.status, 400);
  assert.equal(response.headers.get('cache-control'), 'no-store');
  assert.deepEqual(await response.json(), { error: 'REDEMPTION_FAILED' });
}

function privateRef(purpose, value) {
  const digest = createHmac('sha256', Buffer.from(keys.IDENTITY_KEY, 'hex'))
    .update(JSON.stringify([purpose, value])).digest('hex');
  return adminDb.doc('activations/' + purpose + '_' + digest);
}

async function signIn(email, password) {
  const result = await fetch('http://127.0.0.1:9099/identitytoolkit.googleapis.com/v1/accounts:signInWithPassword?key=demo-dialink', {
    method: 'POST', headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ email, password, returnSecureToken: true }),
  });
  assert.equal(result.status, 200);
  return result.json();
}

async function readWithToken(token, path) {
  const base = 'http://127.0.0.1:8080/v1/projects/demo-dialink/databases/(default)/documents/';
  const response = await fetch(base + path, { headers: { Authorization: 'Bearer ' + token } });
  return response.status;
}

test('solo un canje simultáneo crea la cuenta y la sesión real sigue sin permisos clínicos', async () => {
  const { id, email, file, record, body } = await newAdmission(10);
  const original = (await file.get()).data();
  body.code = body.code.toLowerCase().replaceAll('-', ' ');
  body.documentNumber = ' x-0000010-x ';
  const pair = await Promise.all([redeem(body), redeem(body)]);
  assert.deepEqual(pair.map(r => r.status).sort(), [200, 400]);
  const success = pair.find(r => r.status === 200);
  assert.equal(success.headers.get('cache-control'), 'no-store');
  assert.deepEqual(await success.json(), { next: 'SIGN_IN_TO_VERIFY_EMAIL' });
  await deniedRedemption({ ...body, password: randomUUID() });
  assert.equal((await regenerate(1, randomUUID(), id)).status, 409);

  const activation = (await record.get()).data();
  assert.equal(activation.state, 'AWAITING_EMAIL');
  assert.ok(activation.operationId && activation.consumedAt && !('codeMac' in activation));
  assert.deepEqual((await file.get()).data(), original);
  const patient = await signIn(email, body.password);
  assert.equal(patient.localId, activation.reservedUid);
  assert.equal((await auth.getUser(patient.localId)).emailVerified, false);
  assert.equal((await adminDb.doc('users/' + patient.localId).get()).exists, false);
  assert.equal((await checkSession(patient.idToken)).status, 403);
  await adminDb.doc('dailyRecords/pending').set({ patientId: id, patientUid: patient.localId });
  for (const path of [file.path, record.path, 'dailyRecords/pending']) {
    assert.equal(await readWithToken(patient.idToken, path), 403);
  }
  const saved = JSON.stringify((await adminDb.collection('activations').get()).docs.map(row => [row.id, row.data()]));
  for (const secret of [body.password, body.documentNumber, 'X0000010X', body.code, body.code.replaceAll(' ', '').toUpperCase()]) {
    assert.ok(!saved.includes(secret));
  }
});

test('valida contraseña, documento y código antes de consumir y rechaza campos elegidos por el cliente', async () => {
  const { body, record } = await newAdmission(11);
  for (const change of [
    { password: 'a'.repeat(11) }, { password: ' '.repeat(12) }, { password: 'a'.repeat(129) },
    { password: null }, { documentNumber: '00000000R' }, { code: 'I'.repeat(26) },
    { email: 'other@example.invalid' }, { uid: 'other' }, { role: 'PATIENT' }, { version: 1 },
  ]) await deniedRedemption({ ...body, ...change });
  assert.equal((await record.get()).get('failedAttempts'), 0);
  assert.equal((await redeem(body)).status, 200);
});

test('rechaza la versión manipulada, el código anterior y un código caducado de 48 horas', async () => {
  const { id, record, body } = await newAdmission(12);
  await record.update({ version: 2 });
  await deniedRedemption(body);
  await record.update({ version: 1 });
  const result = await regenerate(1, randomUUID(), id);
  assert.equal(result.status, 201);
  await deniedRedemption(body);
  const { code } = await result.json();
  const now = Date.now();
  await record.update({
    issuedAt: AdminTimestamp.fromMillis(now - 48 * 3600000), expiresAt: AdminTimestamp.fromMillis(now),
  });
  await deniedRedemption({ ...body, code });
  assert.equal((await record.get()).get('state'), 'ISSUED');
});

test('el canje y la regeneración de la misma versión se excluyen mutuamente', async () => {
  const { id, body, record } = await newAdmission(13);
  const [claim, renewal] = await Promise.all([redeem(body), regenerate(1, randomUUID(), id)]);
  if (claim.status === 200) {
    assert.equal(renewal.status, 409);
  } else {
    assert.equal(claim.status, 400);
    assert.equal(renewal.status, 201);
    assert.equal((await redeem({ ...body, code: (await renewal.json()).code })).status, 200);
  }
  assert.equal((await record.get()).get('state'), 'AWAITING_EMAIL');
});

test('exige ficha libre, ambas reservas y equipo activo antes de consumir', async () => {
  const { id, email, file, record, body } = await newAdmission(14);
  for (const ref of [privateRef('dni', body.documentNumber), privateRef('email', email)]) {
    await ref.update({ patientId: 'other' });
    await deniedRedemption(body);
    await ref.update({ patientId: id });
  }
  await file.update({ uid: 'other' });
  await deniedRedemption(body);
  await file.update({ uid: null, nurseId: 'inactive' });
  await deniedRedemption(body);
  await file.update({ nurseId: admission.nurseId, nephrologistId: 'assigned' });
  await deniedRedemption(body);
  assert.equal((await record.get()).get('state'), 'ISSUED');
});

test('un correo ocupado deja la operación en revisión y conserva la cuenta anterior', async () => {
  const { email, body, record } = await newAdmission(15);
  const password = randomUUID();
  const previous = await auth.createUser({ email, password });
  await deniedRedemption(body);
  const activation = (await record.get()).data();
  assert.equal(activation.state, 'LINKING');
  assert.notEqual(activation.reservedUid, previous.uid);
  assert.equal((await signIn(email, password)).localId, previous.uid);
  await assert.rejects(auth.getUser(activation.reservedUid), { code: 'auth/user-not-found' });
});

test('una caída antes o después del alta en Auth no permite otro consumo ni concede acceso', async t => {
  const createUser = auth.createUser.bind(auth);
  for (const afterCreation of [false, true]) {
    const { email, id, body, file, record } = await newAdmission(afterCreation ? 17 : 16);
    // Interrumpir solo el proceso de prueba. No hay interruptores de fallo en la función HTTP.
    const failure = t.mock.method(auth, 'createUser', async properties => {
      if (afterCreation) await createUser(properties);
      throw new Error('Interrupción simulada');
    });
    await assert.rejects(redeemCode(body, 'local-test'), /Interrupción simulada/);
    failure.mock.restore();
    const operation = (await record.get()).data();
    assert.equal(operation.state, 'LINKING');
    assert.ok(operation.operationId && operation.reservedUid && operation.consumedAt && !('codeMac' in operation));
    await deniedRedemption(body);
    assert.equal((await regenerate(1, randomUUID(), id)).status, 409);
    assert.deepEqual((await record.get()).data(), operation);
    assert.equal((await file.get()).get('uid'), null);
    assert.equal((await file.get()).get('accountActivated'), false);
    assert.equal((await adminDb.doc('users/' + operation.reservedUid).get()).exists, false);
    if (afterCreation) {
      assert.equal((await signIn(email, body.password)).localId, operation.reservedUid);
    } else {
      await assert.rejects(auth.getUserByEmail(email), { code: 'auth/user-not-found' });
    }
  }
});

test('si cambia la operación entre Auth y Firestore, la confirmación no la sobrescribe', async t => {
  const { body, record } = await newAdmission(18);
  const createUser = auth.createUser.bind(auth);
  const changedId = randomUUID();
  t.mock.method(auth, 'createUser', async properties => {
    const account = await createUser(properties);
    await record.update({ operationId: changedId });
    return account;
  });
  assert.equal(await redeemCode(body, 'local-test'), false);
  const current = (await record.get()).data();
  assert.equal(current.operationId, changedId);
  assert.equal(current.state, 'LINKING');
});

test('cuenta errores concurrentes, aplica espera progresiva y la conserva al regenerar', async () => {
  const { body, record, id } = await newAdmission(19);
  const wrong = { ...body, code: (body.code[0] === '0' ? '1' : '0') + body.code.slice(1) };
  await Promise.all([deniedRedemption(wrong), deniedRedemption(wrong)]);
  const start = Date.now();
  await deniedRedemption(wrong);
  const blocked = (await record.get()).data();
  assert.equal(blocked.failedAttempts, 3);
  assert.ok(blocked.blockedUntil.toMillis() >= start + 30000);
  const renewal = await regenerate(1, randomUUID(), id);
  assert.equal(renewal.status, 201);
  const { code } = await renewal.json();
  await deniedRedemption({ ...body, code });
  await record.update({ blockedUntil: AdminTimestamp.fromMillis(Date.now() - 1) });
  const next = Date.now();
  await deniedRedemption(wrong);
  assert.ok((await record.get()).get('blockedUntil').toMillis() >= next + 60000);
});

test('limita también documentos desconocidos y el volumen por origen antes de buscar la ficha', async () => {
  const { body } = await newAdmission(20);
  const unknown = { ...body, documentNumber: '00000001R' };
  const attempts = privateRef('attempts', unknown.documentNumber);
  for (let i = 0; i < 7; i++) await deniedRedemption(unknown);
  assert.equal((await attempts.get()).get('attempts').length, 6);
  const current = privateRef('attempts', body.documentNumber);
  const now = AdminTimestamp.now();
  await current.set({ attempts: Array(6).fill(now) });
  await deniedRedemption(body);
  await current.set({ attempts: Array(6).fill(AdminTimestamp.fromMillis(Date.now() - 15 * 60000)) });
  const source = privateRef('origin', 'local-test');
  await source.set({ attempts: Array(60).fill(now) });
  assert.equal(await redeemCode(body, 'local-test'), false);
  assert.equal((await redeem(body)).status, 200);
});

async function pendingAccount(number) {
  const patient = await newAdmission(number);
  assert.equal((await redeem(patient.body)).status, 200);
  const login = await signIn(patient.email, patient.body.password);
  return { ...patient, login, uid: login.localId, profile: adminDb.doc('users/' + login.localId) };
}

async function verifyEmail(patient) {
  // El emulador genera un enlace real. Aplicar su código en memoria, sin imprimirlo ni enviar correo.
  const link = new URL(await auth.generateEmailVerificationLink(patient.email));
  const oobCode = link.searchParams.get('oobCode');
  assert.ok(oobCode && link.searchParams.get('mode') === 'verifyEmail');
  const base = 'http://127.0.0.1:9099/';
  const result = await fetch(base + 'identitytoolkit.googleapis.com/v1/accounts:update?key=demo-dialink', {
    method: 'POST', headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ oobCode }),
  });
  assert.equal(result.status, 200);
  assert.equal((await auth.getUser(patient.uid)).emailVerified, true);
  const refresh = await fetch(base + 'securetoken.googleapis.com/v1/token?key=demo-dialink', {
    method: 'POST', headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ grantType: 'refresh_token', refreshToken: patient.login.refreshToken }),
  });
  assert.equal(refresh.status, 200);
  const { id_token } = await refresh.json();
  assert.ok(id_token);
  return id_token;
}

function statusOf(token) {
  return post('getActivationStatus', {}, token);
}

function complete(token) {
  return post('completeActivation', {}, token);
}

async function expectStatus(response, state, emailVerified) {
  assert.equal(response.status, 200);
  assert.equal(response.headers.get('cache-control'), 'no-store');
  assert.deepEqual(await response.json(), { state, emailVerified });
}

test('solo la cuenta propia con correo verificado y token renovado puede completar la activación', async () => {
  const patient = await pendingAccount(30);
  const { id, file, record, uid, profile, login } = patient;
  await expectStatus(await statusOf(login.idToken), 'AWAITING_EMAIL', false);
  assert.equal((await complete(login.idToken)).status, 403);
  const token = await verifyEmail(patient);
  assert.equal((await complete(login.idToken)).status, 403);
  await expectStatus(await statusOf(token), 'AWAITING_EMAIL', true);
  assert.equal((await profile.get()).exists, false);
  const clinical = adminDb.doc('dailyRecords/activation');
  await clinical.set({ patientId: id, patientUid: uid });
  for (const path of [file.path, clinical.path]) assert.equal(await readWithToken(token, path), 403);

  const original = (await file.get()).data();
  const pending = (await record.get()).data();
  const results = await Promise.all([complete(token), complete(token)]);
  for (const result of results) await expectStatus(result, 'COMPLETED', true);
  const active = await file.get();
  const closed = await record.get();
  const created = await profile.get();
  const activatedAt = active.get('activatedAt');
  assert.ok(activatedAt instanceof AdminTimestamp);
  assert.deepEqual(created.data(), { role: 'PATIENT', active: true, patientId: id });
  assert.deepEqual(active.data(), { ...original, uid, accountActivated: true, activatedAt });
  assert.deepEqual(closed.data(), { ...pending, state: 'COMPLETED', completedAt: activatedAt });
  for (const path of [file.path, clinical.path]) assert.equal(await readWithToken(token, path), 200);
  assert.equal(await readWithToken(token, record.path), 403);
  assert.equal(await readWithToken(token, 'dailyRecords/pending'), 403);
  await expectStatus(await statusOf(token), 'COMPLETED', true);
  await expectStatus(await complete(token), 'COMPLETED', true);
  for (const snapshot of [active, closed, created]) {
    assert.ok(snapshot.updateTime.isEqual((await snapshot.ref.get()).updateTime));
  }
  await profile.update({ active: false });
  assert.equal((await complete(token)).status, 403);
  assert.equal((await statusOf(token)).status, 403);
  assert.equal((await profile.get()).get('active'), false);
  assert.equal(await readWithToken(token, clinical.path), 403);
});

test('rechaza sesiones inválidas, cuentas deshabilitadas y consultas ajenas sin aceptar identificadores', async () => {
  const patient = await pendingAccount(31);
  const token = await verifyEmail(patient);
  for (const operation of ['getActivationStatus', 'completeActivation']) {
    assert.equal((await post(operation, {}, null)).status, 401);
    assert.equal((await post(operation, {}, 'invalid')).status, 401);
    assert.equal((await post(operation, {}, session.idToken)).status, 403);
    assert.equal((await post(operation, { uid: session.localId, patientId }, token)).status, 400);
  }
  await auth.updateUser(patient.uid, { disabled: true });
  assert.equal((await statusOf(token)).status, 401);
  assert.equal((await complete(token)).status, 401);
  assert.equal((await patient.profile.get()).exists, false);
});

test('deniega operaciones ambiguas, identidades sustituidas y cambios de equipo tras el canje', async () => {
  const patient = await pendingAccount(32);
  const { id, file, record, profile, uid, email, body } = patient;
  const token = await verifyEmail(patient);
  const otherNurse = adminDb.doc('users/other-nurse');
  await otherNurse.set({ role: 'NURSE', active: true });
  const original = await record.get();
  const cases = [
    [adminDb.doc('activations/patient_duplicate'), { reservedUid: uid }],
    [record, { reservedUid: 'other' }],
    [record, { operationId: randomUUID() }],
    [record, { state: 'LINKING' }],
    [file, { uid: 'other' }],
    [file, { email: 'different@example.invalid' }],
    [privateRef('dni', body.documentNumber), { patientId: 'other' }],
    [privateRef('email', email), { patientId: 'other' }],
    [file, { nurseId: otherNurse.id }],
    [adminDb.doc('users/' + session.localId), { active: false }],
    [profile, { active: false, role: 'PATIENT', patientId: id }],
    [adminDb.doc('patients/duplicate'), { uid }],
    [adminDb.doc('users/duplicate'), { patientId: id }],
  ];
  for (const [ref, changes] of cases) {
    const before = await ref.get();
    await ref.set(changes, { merge: true });
    try {
      assert.equal((await complete(token)).status, 403, Object.keys(changes)[0]);
      assert.equal((await statusOf(token)).status, 403);
      assert.equal((await file.get()).get('accountActivated'), false);
      assert.equal((await profile.get()).get('active'), ref === profile ? false : undefined);
    } finally {
      if (before.exists) await ref.set(before.data());
      else await ref.delete();
    }
  }
  assert.deepEqual((await record.get()).data(), original.data());
  await expectStatus(await complete(token), 'COMPLETED', true);
});

test('un paciente activo anterior conserva el acceso sin activación ni fecha nuevas', async () => {
  const email = 'previous@example.invalid';
  const password = randomUUID();
  const { uid } = await auth.createUser({ email, password });
  const { idToken } = await signIn(email, password);
  const file = adminDb.doc('patients/previous');
  const profile = adminDb.doc('users/' + uid);
  await file.set({ uid, accountActivated: true, email });
  await profile.set({ role: 'PATIENT', active: true, patientId: file.id });
  assert.equal((await statusOf(idToken)).status, 403);
  assert.equal((await complete(idToken)).status, 403);
  assert.equal(await readWithToken(idToken, file.path), 200);
  assert.equal((await file.get()).get('activatedAt'), undefined);
});

function invite(email, role = 'NURSE') {
  return inviteProfessional('Alba', 'Prueba Local', email, role);
}

async function newInvitation(label, role) {
  const email = label + '@example.invalid';
  const issued = await invite(' ' + email.toUpperCase() + ' ', role);
  assert.ok(issued);
  const record = privateRef('professional', email);
  const body = { email, code: issued.code, password: randomUUID() };
  return { email, body, record };
}

function register(body) {
  return post('registerProfessional', body, null);
}

test('la emisión reserva el correo frente a otras invitaciones, cuentas, perfiles y prealtas', async () => {
  assert.ok(!await invite('invalid@example.invalid', 'PATIENT'));
  assert.ok(!await inviteProfessional('', 'Prueba', 'invalid@example.invalid', 'NURSE'));
  for (const email of ['professional', 'legacy', 'private']) {
    assert.ok(!await invite(email + '@example.invalid'));
  }
  const email = 'reserved@example.invalid';
  const results = await Promise.all([invite(email), invite(email.toUpperCase(), 'NEPHROLOGIST')]);
  assert.equal(results.filter(Boolean).length, 1);
  assert.equal((await create({ requestId: randomUUID(), documentNumber: '00000001R', email })).status, 409);

  const patient = await newAdmission(40);
  assert.ok(!await invite(patient.email));
  const { body, record } = await newInvitation('separate');
  await deniedRedemption({ ...patient.body, code: body.code });
  await deniedRedemption({ ...body, email: patient.email, code: patient.body.code }, register);
  assert.equal((await regenerate(1, randomUUID(), record.id)).status, 403);
  assert.ok(!(await pendingPatients()).some(row => row.patientId === record.id));
  assert.equal((await record.get()).get('failedAttempts'), 0);
  assert.equal((await redeem(patient.body)).status, 200);
});

test('rechaza correo ajeno, rol elegido, código erróneo o caducado y conserva el bloqueo', async () => {
  const { body, record, email } = await newInvitation('blocked');
  const issued = (await record.get()).data();
  assert.equal(issued.kind, 'PROFESSIONAL');
  assert.equal(issued.expiresAt.toMillis() - issued.issuedAt.toMillis(), 48 * 3600000);
  const stored = JSON.stringify(issued);
  for (const secret of [body.code, body.code.replaceAll('-', ''), email]) assert.ok(!stored.includes(secret));
  await deniedRedemption({ ...body, role: 'NEPHROLOGIST' }, register);
  await deniedRedemption({ ...body, email: 'unknown@example.invalid' }, register);
  assert.equal((await record.get()).get('failedAttempts'), 0);
  const wrong = { ...body, code: (body.code[0] === '0' ? '1' : '0') + body.code.slice(1) };
  for (let i = 0; i < 3; i++) await deniedRedemption(wrong, register);
  await deniedRedemption(body, register);
  assert.equal((await record.get()).get('failedAttempts'), 3);
  assert.equal((await privateRef('attempts', email).get()).get('attempts').length, 4);
  const expired = await newInvitation('expired');
  const now = Date.now();
  await expired.record.update({
    issuedAt: AdminTimestamp.fromMillis(now - 48 * 3600000), expiresAt: AdminTimestamp.fromMillis(now),
  });
  await deniedRedemption(expired.body, register);
  assert.equal((await expired.record.get()).get('state'), 'ISSUED');
});

test('una cuenta creada entre emisión y canje deja LINKING sin sustituir sus credenciales', async () => {
  const { email, body, record } = await newInvitation('occupied');
  const password = randomUUID();
  const previous = await auth.createUser({ email, password });
  await deniedRedemption(body, register);
  const operation = (await record.get()).data();
  assert.equal(operation.state, 'LINKING');
  assert.notEqual(operation.reservedUid, previous.uid);
  assert.ok(!('codeMac' in operation) && !JSON.stringify(operation).includes(body.password));
  await deniedRedemption(body, register);
  const login = await signIn(email, password);
  assert.equal(login.localId, previous.uid);
  assert.equal((await statusOf(login.idToken)).status, 403);
  assert.equal((await adminDb.doc('users/' + operation.reservedUid).get()).exists, false);
});

test('detecta sustituciones de rol y de reserva antes y después de crear la cuenta', async () => {
  const { email, body, record } = await newInvitation('tampered');
  await record.update({ role: 'NEPHROLOGIST' });
  await deniedRedemption(body, register);
  await record.update({ role: 'NURSE' });
  assert.equal((await register(body)).status, 200);
  const login = await signIn(email, body.password);
  const token = await verifyEmail({ login, email, uid: login.localId });
  await record.update({ role: 'NEPHROLOGIST' });
  assert.equal((await complete(token)).status, 403);
  await record.update({ role: 'NURSE' });
  await privateRef('email', email).set({ patientId: 'other' });
  assert.equal((await complete(token)).status, 403);
  assert.equal((await adminDb.doc('users/' + login.localId).get()).exists, false);
});

for (const role of ['NEPHROLOGIST', 'NURSE']) {
  test(role + ' solo obtiene permisos de su rol y asignación tras verificar y completar', async () => {
    const nurse = role === 'NURSE';
    const { email, body, record } = await newInvitation(role.toLowerCase(), role);
    body.email = ' ' + email.toUpperCase() + ' ';
    const results = await Promise.all([register(body), register(body)]);
    assert.deepEqual(results.map(r => r.status).sort(), [200, 400]);
    assert.deepEqual(await results.find(r => r.status === 200).json(), { next: 'SIGN_IN_TO_VERIFY_EMAIL' });
    await deniedRedemption(body, register);
    const login = await signIn(email, body.password);
    const uid = login.localId;
    const profile = adminDb.doc('users/' + uid);
    const pending = (await record.get()).data();
    assert.equal(pending.reservedUid, uid);
    assert.ok(pending.consumedAt && !('codeMac' in pending) && !JSON.stringify(pending).includes(body.password));
    const file = adminDb.doc('patients/assigned-' + role);
    const clinical = adminDb.doc('dailyRecords/assigned-' + role);
    await file.set({ uid: 'fiction', accountActivated: true,
      nephrologistId: nurse ? session.localId : uid, nurseId: nurse ? uid : 'assigned' });
    await clinical.set({ patientId: file.id, patientUid: 'fiction', status: 'PENDING' });
    await expectStatus(await statusOf(login.idToken), 'AWAITING_EMAIL', false);
    assert.equal((await complete(login.idToken)).status, 403);
    assert.equal((await checkSession(login.idToken)).status, 403);
    assert.equal(await readWithToken(login.idToken, file.path), 403);
    const token = await verifyEmail({ email, uid, login });
    assert.equal((await complete(login.idToken)).status, 403);
    await expectStatus(await statusOf(token), 'AWAITING_EMAIL', true);
    assert.equal(await readWithToken(token, clinical.path), 403);
    assert.equal((await profile.get()).exists, false);
    await expectStatus(await complete(token), 'COMPLETED', true);
    const active = await profile.get();
    assert.deepEqual(active.data(), { active: true, role, name: 'Alba', surname: 'Prueba Local' });
    assert.ok((await adminDb.collection('patients').where('uid', '==', uid).get()).empty);
    await expectStatus(await complete(token), 'COMPLETED', true);
    assert.ok(active.updateTime.isEqual((await profile.get()).updateTime));
    assert.deepEqual(await (await checkSession(token)).json(), { role });
    for (const path of [file.path, clinical.path]) assert.equal(await readWithToken(token, path), 200);
    for (const path of [record.path, 'patients/previous']) assert.equal(await readWithToken(token, path), 403);
    const list = await post('listNurses', {}, token);
    assert.equal(list.status, nurse ? 403 : 200);
    const client = environment.authenticatedContext(uid).firestore();
    await assert.rejects(updateDoc(doc(client, profile.path), { role: nurse ? 'NEPHROLOGIST' : 'NURSE' }),
      { code: 'permission-denied' });
    const review = updateDoc(doc(client, clinical.path), {
      status: 'VALIDATED', reviewedBy: uid, reviewedAt: serverTimestamp(), nurseNotes: '',
    });
    if (nurse) {
      await review;
      const { nurses } = await (await post('listNurses', {})).json();
      assert.ok(nurses.some(row => row.id === uid && row.name === 'Alba Prueba Local'));
    } else await assert.rejects(review, { code: 'permission-denied' });
    await profile.update({ active: false });
    assert.equal((await complete(token)).status, 403);
    assert.equal(await readWithToken(token, file.path), 403);
  });
}
