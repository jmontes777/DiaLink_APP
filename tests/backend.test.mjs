import assert from 'node:assert/strict';
import { createHmac, randomUUID } from 'node:crypto';
import { readFileSync } from 'node:fs';
import { parseEnv } from 'node:util';
import { after, before, test } from 'node:test';
import { initializeTestEnvironment } from '@firebase/rules-unit-testing';
import {
  collection, deleteDoc, doc, getDocFromServer, getDocsFromServer,
  setDoc, setLogLevel, Timestamp, updateDoc,
} from 'firebase/firestore';

const projectId = 'demo-dialink';
assert.equal(process.env.GCLOUD_PROJECT, projectId);
assert.equal(process.env.FIREBASE_AUTH_EMULATOR_HOST, '127.0.0.1:9099');
assert.equal(process.env.FIRESTORE_EMULATOR_HOST, '127.0.0.1:8080');
const endpoint = 'http://127.0.0.1:5001/demo-dialink/us-central1/';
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
    const keys = parseEnv(readFileSync('functions/.env.local', 'utf8'));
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
    const keys = parseEnv(readFileSync('functions/.env.local', 'utf8'));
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
