import assert from 'node:assert/strict';
import { after, before, test } from 'node:test';
import { initializeTestEnvironment } from '@firebase/rules-unit-testing';
import {
  addDoc, collection, deleteDoc, doc, documentId, getDocFromServer, getDocsFromServer,
  endAt, orderBy, query, serverTimestamp, setDoc, setLogLevel, startAt, Timestamp, updateDoc, where, writeBatch,
} from 'firebase/firestore';

// Solo se admite el proyecto de demostración iniciado por npm test.
const projectId = 'demo-dialink';
const host = '127.0.0.1';
const port = 8080;
assert.equal(process.env.GCLOUD_PROJECT, projectId, 'Proyecto de prueba incorrecto');
assert.equal(process.env.FIRESTORE_EMULATOR_HOST, `${host}:${port}`, 'Se requiere el emulador local');

const profiles = {
  alice: { role: 'PATIENT', active: true },
  bob: { role: 'PATIENT', active: true },
  inactive: { role: 'PATIENT', active: false },
  wrongRole: { role: 'UNKNOWN', active: true },
  wrongFlag: { role: 'PATIENT', active: 'true' },
  nurse: { role: 'NURSE', active: true },
  doctor: { role: 'NEPHROLOGIST', active: true },
  missing: { role: 'PATIENT', active: true },
  foreign: { role: 'PATIENT', active: true },
  disabled: { role: 'PATIENT', active: true },
  unlinked: { role: 'PATIENT', active: true },
};

const fileId = uid => 'file-' + uid;
for (const [uid, profile] of Object.entries(profiles)) {
  if (uid !== 'unlinked') profile.patientId = fileId(uid);
}

const start = Timestamp.fromDate(new Date('2026-12-12T23:50:00+01:00'));
const end = Timestamp.fromDate(new Date('2026-12-13T00:10:00+01:00'));

// Mismos campos que FirestoreRepo. Las observaciones son opcionales.
const records = {
  dailyRecords: {
    recordedAt: start, weightKg: 72.5, systolic: 120, diastolic: 80, orificeStatus: 'GOOD', status: 'PENDING',
  },
  exchanges: { startedAt: start, endedAt: end, exchangeNumber: 1, drainedVolumeMl: 1800.5, appearance: 'CLEAR' },
};

function payload(path, patientUid) {
  const data = { patientUid, patientId: fileId(patientUid), createdAt: serverTimestamp(), ...records[path] };
  if (path === 'exchanges') data.dailyRecordId = patientUid;
  return data;
}

let environment;
const clients = {};
before(async () => {
  setLogLevel('silent');
  // La CLI carga firestore.rules desde firebase.json al iniciar el emulador.
  environment = await initializeTestEnvironment({ projectId, firestore: { host, port } });
  const identities = [...Object.keys(profiles), 'noProfile'];
  await environment.withSecurityRulesDisabled(async context => {
    const db = context.firestore();
    const batch = writeBatch(db);
    for (const [uid, profile] of Object.entries(profiles)) {
      batch.set(doc(db, 'users', uid), profile);
    }
    // Cada identidad tiene documentos propios para aislar los fallos de autorización.
    for (const uid of identities) {
      if (uid !== 'missing') {
        batch.set(doc(db, 'patients', fileId(uid)), {
          uid: uid === 'foreign' ? 'bob' : uid,
          accountActivated: uid !== 'disabled', nurseId: 'nurse', nephrologistId: 'doctor',
        });
      }
      for (const path of Object.keys(records)) {
        batch.set(doc(db, path, uid), payload(path, uid));
      }
    }
    batch.set(doc(db, 'dailyRecords', 'wrongUid'), { ...payload('dailyRecords', 'alice'), patientUid: 'bob' });
    batch.set(doc(db, 'dailyRecords', 'wrongFile'), { ...payload('dailyRecords', 'alice'), patientId: fileId('bob') });
    await batch.commit();
  });
  for (const uid of identities) {
    clients[uid] = environment.authenticatedContext(uid).firestore();
  }
  clients.guest = environment.unauthenticatedContext().firestore();
});
after(async () => environment?.cleanup());

// Un error de red, de formato del SDK o de configuración nunca cuenta como denegación.
function denied(operation) {
  return assert.rejects(operation, { code: 'permission-denied' });
}

test('15 · Cada perfil autenticado puede leer su propio documento de acceso', async () => {
  for (const [uid, profile] of Object.entries(profiles)) {
    const snapshot = await getDocFromServer(doc(clients[uid], 'users', uid));
    assert.deepEqual(snapshot.data(), profile);
  }
});

test('15 · No se permite leer perfiles ajenos, listar usuarios ni consultar sin sesión', async () => {
  await denied(getDocFromServer(doc(clients.alice, 'users', 'bob')));
  await denied(getDocsFromServer(collection(clients.alice, 'users')));
  await denied(getDocFromServer(doc(clients.guest, 'users', 'alice')));
});

test('14 · El cliente no puede crear, cambiar ni borrar la autorización', async () => {
  const profile = doc(clients.alice, 'users', 'alice');
  await denied(setDoc(doc(clients.noProfile, 'users', 'noProfile'), profiles.alice));
  await denied(updateDoc(profile, { role: 'NURSE' }));
  await denied(updateDoc(doc(clients.inactive, 'users', 'inactive'), { active: true }));
  await denied(deleteDoc(profile));
});

for (const path of Object.keys(records)) {
  const ref = uid => doc(clients.alice, path, uid);
  const ownQuery = uid => query(collection(clients[uid], path), where('patientUid', '==', uid),
    where('patientId', '==', fileId(uid)));
  const create = (uid, data) => addDoc(collection(clients[uid], path), data);

  test(`${path === 'dailyRecords' ? '01' : '02'} · ${path} · Crear registros propios válidos`, async () => {
    const variants = path === 'dailyRecords'
      ? [{}, { orificeStatus: 'MEDIUM', notes: 'Prueba' }, { orificeStatus: 'BAD' }]
      : [{}, { exchangeNumber: 2, appearance: 'CLOUDY' }, { exchangeNumber: 3, appearance: 'HEMATIC' }];
    for (const fields of variants) {
      const data = { ...payload(path, 'alice'), ...fields };
      const saved = await create('alice', data);
      const snapshot = await getDocFromServer(saved);
      assert.ok(snapshot.get('createdAt') instanceof Timestamp);
      assert.deepEqual(snapshot.data(), { ...data, createdAt: snapshot.get('createdAt') });
    }
  });

  test(`03 · ${path} · Leer un registro propio`, async () => {
    assert.equal((await getDocFromServer(ref('alice'))).get('patientUid'), 'alice');
  });
  test(`04 · ${path} · Denegar lectura ajena`, () => denied(getDocFromServer(ref('bob'))));
  test(`05 · ${path} · Denegar UID manipulado`, () => denied(create('alice', payload(path, 'bob'))));

  for (const [scenario, uid] of [
    ['06', 'inactive'], ['08', 'guest'], ['09', 'noProfile'], ['10', 'wrongRole'],
    ['25', 'foreign'], ['26', 'missing'], ['26', 'disabled'], ['25', 'unlinked'],
    ['11', 'wrongFlag'], ['12', 'nurse'], ['13', 'doctor'],
  ]) {
    const owner = uid === 'guest' ? 'alice' : uid;
    test(`${scenario} · ${path} · Denegar creación a ${uid}`, async () => {
      await denied(create(uid, payload(path, owner)));
      if (uid === 'nurse' || uid === 'doctor') await denied(create(uid, payload(path, 'alice')));
    });
    test(`${uid === 'inactive' ? '07' : scenario} · ${path} · Denegar lectura a ${uid}`, async () => {
      await denied(getDocFromServer(doc(clients[uid], path, owner)));
      await denied(getDocsFromServer(ownQuery(uid)));
    });
  }

  test(`23 · ${path} · Filtrar por el UID propio`, async () => {
    const result = await getDocsFromServer(ownQuery('alice'));
    assert.ok(result.docs.some(snapshot => snapshot.id === 'alice'));
    assert.ok(result.docs.every(snapshot => snapshot.get('patientUid') === 'alice'));
  });
  test(`24 · ${path} · Denegar consultas generales y filtradas por otro UID`, async () => {
    const all = collection(clients.alice, path);
    await denied(getDocsFromServer(all));
    await denied(getDocsFromServer(query(all, where('patientUid', '==', 'bob'))));
  });

  test(`21 · ${path} · Denegar modificación y eliminación de datos propios`, async () => {
    const changes = path === 'dailyRecords' ? { weightKg: 73 } : { drainedVolumeMl: 1900 };
    await denied(updateDoc(ref('alice'), changes));
    await denied(deleteDoc(ref('alice')));
  });

  function rejectField(scenario, field, value) {
    test(`${scenario} · ${path} · Rechazar ${field} = ${String(value)} (${typeof value})`, () => {
      return denied(create('alice', { ...payload(path, 'alice'), [field]: value }));
    });
  }

  rejectField('25', 'patientId', fileId('bob'));
  rejectField('25', 'patientId', 2);
  rejectField('05', 'patientUid', 'bob');
  test(`24 · ${path} · Requerir los dos filtros de propiedad`, async () => {
    const all = collection(clients.alice, path);
    await denied(getDocsFromServer(query(all, where('patientUid', '==', 'alice'))));
    await denied(getDocsFromServer(query(all, where('patientId', '==', fileId('alice')))));
  });
  test(`Reintento · ${path} · Consultar el ID y evitar duplicar o reemplazar`, async () => {
    const target = ref('retry');
    const lookup = query(ownQuery('alice'), orderBy(documentId()), startAt(target.id), endAt(target.id));
    const data = payload(path, 'alice');
    assert.ok((await getDocsFromServer(lookup)).empty);
    await setDoc(target, data);
    const saved = await getDocsFromServer(lookup);
    assert.equal(saved.size, 1);
    assert.deepEqual(saved.docs[0].data(), { ...data, createdAt: saved.docs[0].get('createdAt') });
    await denied(setDoc(target, data));
    assert.deepEqual((await getDocFromServer(target)).data(), saved.docs[0].data());
  });
  rejectField('16', 'extra', true);
  for (const field of Object.keys(payload(path, 'alice'))) {
    test(`17 · ${path} · Rechazar ausencia de ${field}`, () => {
      const data = payload(path, 'alice');
      delete data[field];
      return denied(create('alice', data));
    });
  }

  rejectField('18', 'patientUid', 123);
  const fields = path === 'dailyRecords'
    ? ['weightKg', 'systolic', 'diastolic'] : ['drainedVolumeMl', 'exchangeNumber'];
  for (const field of fields) {
    rejectField('18', field, '1');
    for (const value of [-1, 0, NaN, -Infinity, Infinity]) {
      rejectField('19', field, value);
    }
  }
  rejectField('22', 'createdAt', Timestamp.fromMillis(0));
  rejectField('22', 'createdAt', 'ayer');

  if (path === 'dailyRecords') {
    rejectField('22', 'recordedAt', 'ayer');
    rejectField('18', 'systolic', 120.5);
    rejectField('18', 'diastolic', 80.5);
    rejectField('18', 'orificeStatus', 'UNKNOWN');
    rejectField('18', 'notes', 123);
    rejectField('18', 'notes', null);
    rejectField('20', 'status', 'APPROVED');
    test('21 · El paciente no puede cambiar PENDING tras guardar', () => {
      return denied(updateDoc(ref('alice'), { status: 'APPROVED' }));
    });
  } else {
    rejectField('27', 'dailyRecordId', 'absent');
    rejectField('27', 'dailyRecordId', 'alice/other/id');
    rejectField('27', 'dailyRecordId', 123);
    for (const id of ['bob', 'wrongUid', 'wrongFile']) rejectField('28', 'dailyRecordId', id);
    rejectField('29', 'startedAt', '23:50');
    rejectField('29', 'endedAt', 123);
    rejectField('29', 'endedAt', Timestamp.fromMillis(start.toMillis() - 1));
    rejectField('16', 'status', 'PENDING');
    rejectField('18', 'appearance', 'UNKNOWN');
    rejectField('18', 'exchangeNumber', 1.5);
    // Comprobación de coherencia con el selector actual. El máximo definitivo sigue pendiente.
    rejectField('19 · Selector 1–3', 'exchangeNumber', 4);
  }
}

test('25 · Solo se puede obtener la ficha propia activada, sin editar asignaciones', async () => {
  const file = doc(clients.alice, 'patients', fileId('alice'));
  assert.equal((await getDocFromServer(file)).get('uid'), 'alice');
  await denied(getDocFromServer(doc(clients.alice, 'patients', fileId('bob'))));
  await denied(getDocsFromServer(collection(clients.alice, 'patients')));
  for (const uid of ['inactive', 'disabled', 'foreign', 'unlinked', 'nurse', 'doctor']) {
    await denied(getDocFromServer(doc(clients[uid], 'patients', fileId(uid))));
  }
  for (const field of ['nurseId', 'nephrologistId', 'uid']) {
    await denied(updateDoc(file, { [field]: 'bob' }));
  }
  await denied(updateDoc(file, { accountActivated: false }));
  await denied(updateDoc(doc(clients.alice, 'users', 'alice'), { patientId: fileId('bob') }));
});

test('Vincular varias constantes del mismo día y un intercambio que cruza medianoche', async () => {
  const db = clients.alice;
  const first = await addDoc(collection(db, 'dailyRecords'), payload('dailyRecords', 'alice'));
  const second = await addDoc(collection(db, 'dailyRecords'), payload('dailyRecords', 'alice'));
  assert.notEqual(first.id, second.id);
  const exchange = await addDoc(collection(db, 'exchanges'), {
    ...payload('exchanges', 'alice'), dailyRecordId: second.id,
  });
  assert.equal((await getDocFromServer(exchange)).get('dailyRecordId'), second.id);
});

// Pendientes 30–34: consultas por asignación profesional en la próxima fase.
