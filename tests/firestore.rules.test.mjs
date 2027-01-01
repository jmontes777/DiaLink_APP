import assert from 'node:assert/strict';
import { after, before, test } from 'node:test';
import { initializeTestEnvironment } from '@firebase/rules-unit-testing';
import {
  addDoc, collection, deleteDoc, deleteField, doc, documentId, getDocFromServer, getDocsFromServer,
  endAt, limit, orderBy, query, runTransaction, serverTimestamp, setDoc, setLogLevel, startAt, Timestamp, updateDoc, where, writeBatch,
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
// Los profesionales reales de la prueba no necesitan patientId en su perfil.
profiles.nextNurse = { role: 'NURSE', active: true };
profiles.nextDoctor = { role: 'NEPHROLOGIST', active: true };
profiles.inactiveNurse = { role: 'NURSE', active: false };
profiles.inactiveDoctor = { role: 'NEPHROLOGIST', active: false };
profiles.invalidNurse = { role: 'NURSE', active: 'true' };
profiles.noRole = { active: true };
const team = { nurseId: 'nurse', nephrologistId: 'doctor' };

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
        // Bob tiene los UID cruzados para detectar autorizaciones por el campo del otro rol.
        const assignments = uid === 'bob' ? { nurseId: 'doctor', nephrologistId: 'nurse' }
          : ['alice', 'disabled'].includes(uid) ? team : {};
        batch.set(doc(db, 'patients', fileId(uid)), {
          uid: uid === 'foreign' ? 'bob' : uid,
          accountActivated: uid !== 'disabled', ...assignments,
        });
      }
      for (const path of Object.keys(records)) {
        batch.set(doc(db, path, uid), payload(path, uid));
      }
    }
    batch.set(doc(db, 'dailyRecords', 'wrongUid'), { ...payload('dailyRecords', 'alice'), patientUid: 'bob' });
    batch.set(doc(db, 'dailyRecords', 'wrongFile'), { ...payload('dailyRecords', 'alice'), patientId: fileId('bob') });
    for (const dailyRecordId of ['bob', 'absent', 'wrongUid', 'wrongFile']) {
      batch.set(doc(db, 'exchanges', 'bad-' + dailyRecordId), { ...payload('exchanges', 'alice'), dailyRecordId });
    }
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
    rejectField('22', 'recordedAt', Timestamp.fromMillis(Date.now() + 86400000));
    test('M-02 · Medición anterior con fecha de creación del servidor', async () => {
      const recordedAt = Timestamp.fromMillis(Date.now() - 86400000);
      const ref = await create('alice', { ...payload(path, 'alice'), recordedAt });
      const saved = (await getDocFromServer(ref)).data();
      assert.ok(saved.recordedAt.isEqual(recordedAt));
      assert.ok(saved.createdAt.toMillis() > recordedAt.toMillis());
    });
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
    test('Líquidos · sin pauta admite una toma superior a tres sin inventar una versión', async () => {
      await create('alice', { ...payload(path, 'alice'), exchangeNumber: 7 });
      await denied(create('alice', { ...payload(path, 'alice'), prescriptionVersionId: 'inventada' }));
    });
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

// Consultas equivalentes a las de FirestoreRepo, siempre con las reglas habilitadas.
function assignedPatients(db, field, uid) {
  return query(collection(db, 'patients'), where(field, '==', uid), where('accountActivated', '==', true));
}

function clinicalQuery(db, path, uid, dailyRecordId = uid) {
  const filters = [where('patientId', '==', fileId(uid)), where('patientUid', '==', uid)];
  if (path === 'exchanges') filters.push(where('dailyRecordId', '==', dailyRecordId));
  return query(collection(db, path), ...filters);
}

async function denyPatientAccess(db, uid) {
  await denied(getDocFromServer(doc(db, 'patients', fileId(uid))));
  for (const path of Object.keys(records)) {
    await denied(getDocFromServer(doc(db, path, uid)));
    await denied(getDocsFromServer(clinicalQuery(db, path, uid)));
  }
}

// Solo la preparación y restauración de la asignación usan privilegios de administración.
async function withAssignment(field, uid, checkAccess) {
  const assign = value => environment.withSecurityRulesDisabled(context =>
    updateDoc(doc(context.firestore(), 'patients', fileId('alice')), { [field]: value }));
  await assign(uid);
  try {
    await checkAccess();
  } finally {
    await assign(team[field]);
  }
}

for (const [uid, field, replacement] of [
  ['nurse', 'nurseId', 'nextNurse'], ['doctor', 'nephrologistId', 'nextDoctor'],
]) {
  const otherField = field === 'nurseId' ? 'nephrologistId' : 'nurseId';

  test(`30 · ${uid} · Obtener la ficha asignada y listar solo las activadas del equipo`, async () => {
    const db = clients[uid];
    const patient = await getDocFromServer(doc(db, 'patients', fileId('alice')));
    assert.equal(patient.get(field), uid);
    const result = await getDocsFromServer(assignedPatients(db, field, uid));
    assert.deepEqual(result.docs.map(d => d.id), [patient.id]);
  });

  test(`30 · ${uid} · Denegar fichas y registros ajenos, sin activar o sin ficha`, async () => {
    for (const patient of ['bob', 'disabled', 'missing']) await denyPatientAccess(clients[uid], patient);
  });

  test(`31 · ${uid} · Denegar listados generales, de otro profesional o por el otro rol`, async () => {
    const db = clients[uid];
    const patients = collection(db, 'patients');
    await denied(getDocsFromServer(patients));
    await denied(getDocsFromServer(query(patients, where('accountActivated', '==', true))));
    await denied(getDocsFromServer(query(patients, where(field, '==', uid))));
    await denied(getDocsFromServer(assignedPatients(db, field, replacement)));
    await denied(getDocsFromServer(assignedPatients(db, otherField, uid)));
    await denied(getDocsFromServer(collection(db, 'users')));
    await denied(getDocFromServer(doc(db, 'users', 'alice')));
  });

  for (const path of Object.keys(records)) {
    test(`31 · ${uid} · Consultar ${path} del paciente asignado por ID y con filtros`, async () => {
      const db = clients[uid];
      const direct = await getDocFromServer(doc(db, path, 'alice'));
      assert.equal(direct.get('patientUid'), 'alice');
      const result = await getDocsFromServer(clinicalQuery(db, path, 'alice'));
      assert.ok(result.docs.some(d => d.id === direct.id));
      for (const item of result.docs) {
        assert.equal(item.get('patientId'), fileId('alice'));
        assert.equal(item.get('patientUid'), 'alice');
        if (path === 'exchanges') assert.equal(item.get('dailyRecordId'), 'alice');
      }
    });

    test(`31 · ${uid} · Denegar consultas de ${path} sin todos los filtros`, async () => {
      const all = collection(clients[uid], path);
      const filters = [where('patientId', '==', fileId('alice')), where('patientUid', '==', 'alice')];
      if (path === 'exchanges') filters.push(where('dailyRecordId', '==', 'alice'));
      await denied(getDocsFromServer(all));
      for (const omitted of filters) {
        await denied(getDocsFromServer(query(all, ...filters.filter(f => f !== omitted))));
      }
      await denied(getDocsFromServer(query(all, where('patientId', 'in', [fileId('alice'), fileId('bob')]),
        where('patientUid', '==', 'alice'))));
    });

    test(`34 · ${uid} · Denegar creación como paciente, modificación y borrado en ${path}`, async () => {
      const db = clients[uid];
      const record = doc(db, path, 'alice');
      await denied(addDoc(collection(db, path), payload(path, 'alice')));
      await denied(updateDoc(record, path === 'dailyRecords' ? { status: 'APPROVED' } : { exchangeNumber: 2 }));
      await denied(deleteDoc(record));
    });
  }

  test(`31 · ${uid} · Denegar vínculos incoherentes y registros diarios inexistentes`, async () => {
    const db = clients[uid];
    for (const id of ['wrongUid', 'wrongFile']) await denied(getDocFromServer(doc(db, 'dailyRecords', id)));
    for (const id of ['bob', 'absent', 'wrongUid', 'wrongFile']) {
      await denied(getDocFromServer(doc(db, 'exchanges', 'bad-' + id)));
      await denied(getDocsFromServer(clinicalQuery(db, 'exchanges', 'alice', id)));
    }
  });

  test(`33 · ${uid} · Reasignar revoca el acceso anterior y conserva el del otro rol y el paciente`, async () => {
    const db = clients[uid];
    const list = assignedPatients(db, field, uid);
    assert.equal((await getDocsFromServer(list)).size, 1);
    await withAssignment(field, replacement, async () => {
      assert.ok((await getDocsFromServer(list)).empty);
      await denyPatientAccess(db, 'alice');
      const next = clients[replacement];
      assert.equal((await getDocsFromServer(assignedPatients(next, field, replacement))).size, 1);
      for (const reader of [next, clients[team[otherField]], clients.alice]) {
        assert.equal((await getDocFromServer(doc(reader, 'patients', fileId('alice')))).get(field), replacement);
        for (const path of Object.keys(records)) {
          assert.ok(!(await getDocsFromServer(clinicalQuery(reader, path, 'alice'))).empty);
        }
      }
    });
  });

  test(`34 · ${uid} · Denegar cambios de rol, ficha y equipo, incluso la autoasignación`, async () => {
    const db = clients[uid];
    await denied(updateDoc(doc(db, 'users', uid), { role: 'PATIENT' }));
    await denied(updateDoc(doc(db, 'patients', fileId('bob')), { [field]: uid }));
    const patient = doc(db, 'patients', fileId('alice'));
    await denied(updateDoc(patient, { [field]: replacement }));
    await denied(updateDoc(patient, { uid }));
    await denied(deleteDoc(patient));
    await denied(setDoc(doc(db, 'patients', 'new'), { uid: 'alice', accountActivated: true, ...team }));
  });
}

for (const [uid, field] of [
  ['inactiveNurse', 'nurseId'], ['inactiveDoctor', 'nephrologistId'], ['invalidNurse', 'nurseId'],
  ['noProfile', 'nurseId'], ['noRole', 'nephrologistId'], ['wrongRole', 'nurseId'], ['bob', 'nurseId'],
]) {
  test(`32 · ${uid} · La asignación sin perfil profesional activo y válido no autoriza lecturas`, async () => {
    await withAssignment(field, uid, async () => {
      const db = clients[uid];
      await denied(getDocsFromServer(assignedPatients(db, field, uid)));
      await denyPatientAccess(db, 'alice');
    });
  });
}

test('32 · Denegar consultas profesionales sin sesión, aunque se conozcan los filtros', async () => {
  await denied(getDocsFromServer(assignedPatients(clients.guest, 'nurseId', team.nurseId)));
  await denyPatientAccess(clients.guest, 'alice');
});

function review(uid = 'nurse', nurseNotes = 'Revisión de prueba') {
  return { status: 'VALIDATED', reviewedBy: uid, reviewedAt: serverTimestamp(), nurseNotes };
}

for (const path of Object.keys(records)) {
  const ref = (id = 'alice', uid = 'nurse') => doc(clients[uid], path, id);
  const create = async () => {
    const data = payload(path, 'alice');
    if (path === 'dailyRecords') data.notes = 'Observación original';
    const saved = await addDoc(collection(clients.alice, path), data);
    return ref(saved.id);
  };

  test(`Revisión · ${path} · Guardar una vez, releer y conservar los datos originales`, async () => {
    const target = await create();
    const original = (await getDocFromServer(target)).data();
    const fields = review('nurse', 'a'.repeat(1000));
    await updateDoc(target, fields);
    const saved = (await getDocFromServer(target)).data();
    assert.ok(saved.reviewedAt instanceof Timestamp);
    assert.deepEqual(saved, { ...original, ...fields, reviewedAt: saved.reviewedAt });
    await denied(updateDoc(target, review()));
    await denied(updateDoc(target, { nurseNotes: 'Sustituir' }));
    await denied(updateDoc(target, { reviewedAt: deleteField() }));
    await denied(updateDoc(target, { status: 'PENDING' }));
    await denied(setDoc(target, original));
    await denied(deleteDoc(target));
    for (const reader of ['nurse', 'doctor', 'alice']) {
      assert.deepEqual((await getDocFromServer(ref(target.id, reader))).data(), saved);
    }
  });

  test(`Revisión · ${path} · Rechazar paciente, nefrólogo, otro enfermero y acceso sin sesión`, async () => {
    for (const uid of ['alice', 'doctor', 'nextNurse', 'guest']) {
      await denied(updateDoc(ref('alice', uid), review(uid)));
    }
    for (const id of ['disabled', 'missing', 'bob']) await denied(updateDoc(ref(id), review()));
    const badIds = path === 'dailyRecords' ? ['wrongFile', 'wrongUid']
      : ['bad-absent', 'bad-bob', 'bad-wrongFile', 'bad-wrongUid'];
    for (const id of badIds) await denied(updateDoc(ref(id), review()));
  });

  test(`Revisión · ${path} · Asignar sin perfil activo de enfermería no basta`, async () => {
    for (const uid of ['inactiveNurse', 'invalidNurse', 'noProfile', 'noRole', 'wrongRole', 'doctor', 'alice']) {
      await withAssignment('nurseId', uid, () => denied(updateDoc(ref('alice', uid), review(uid))));
    }
  });

  test(`Revisión · ${path} · Solo la nueva asignación puede validar`, async () => {
    const target = await create();
    await withAssignment('nurseId', 'nextNurse', async () => {
      await denied(updateDoc(target, review()));
      await updateDoc(ref(target.id, 'nextNurse'), review('nextNurse', ''));
    });
    await denied(updateDoc(target, review()));
    assert.equal((await getDocFromServer(target)).get('reviewedBy'), 'nextNurse');
  });

  test(`Revisión · ${path} · Exigir identidad, fecha del servidor y notas de hasta 1000 caracteres`, async () => {
    for (const change of [
      { reviewedBy: 'nextNurse' }, { reviewedAt: start }, { status: 'PENDING' }, { status: 'NORMAL' },
      { nurseNotes: 1 }, { nurseNotes: null }, { nurseNotes: 'a'.repeat(1001) }, { other: true },
    ]) await denied(updateDoc(ref(), { ...review(), ...change }));
    for (const key of Object.keys(review())) {
      const partial = review();
      delete partial[key];
      await denied(updateDoc(ref(), partial));
      await denied(addDoc(collection(clients.alice, path), { ...payload(path, 'alice'), [key]: review()[key] }));
    }
  });

  test(`Revisión · ${path} · Prohibir cambios y borrados de cualquier dato original`, async () => {
    const target = await create();
    const before = (await getDocFromServer(target)).data();
    for (const [key, value] of Object.entries(before)) {
      if (key === 'status') continue;
      const replacement = value instanceof Timestamp ? Timestamp.fromMillis(0)
        : typeof value === 'number' ? value + 1 : 'otro';
      for (const change of [replacement, deleteField()]) {
        await denied(updateDoc(target, { ...review(), [key]: change }));
      }
    }
    assert.deepEqual((await getDocFromServer(target)).data(), before);
  });

  test(`Revisión · ${path} · Compatibilidad sin estado y rechazo de estados ambiguos`, async () => {
    const target = await create();
    const seed = data => environment.withSecurityRulesDisabled(context =>
      updateDoc(doc(context.firestore(), path, target.id), data));
    await seed({ status: 'UNKNOWN' });
    await denied(updateDoc(target, review()));
    await seed({ status: deleteField(), nurseNotes: 'Preexistente' });
    await denied(updateDoc(target, review()));
    await seed({ nurseNotes: deleteField() });
    await updateDoc(target, review());
    assert.equal((await getDocFromServer(target)).get('status'), 'VALIDATED');
  });

  test(`Revisión · ${path} · Dos clientes simultáneos solo pueden guardar una revisión`, async () => {
    const target = await create();
    const other = environment.authenticatedContext('nurse').firestore();
    const writes = await Promise.allSettled([target, doc(other, path, target.id)].map((item, index) =>
      updateDoc(item, review('nurse', String(index)))));
    assert.equal(writes.filter(r => r.status === 'fulfilled').length, 1);
    assert.equal(writes.find(r => r.status === 'rejected').reason.code, 'permission-denied');
    assert.equal((await getDocFromServer(target)).get('nurseNotes'),
      String(writes.findIndex(r => r.status === 'fulfilled')));
  });
}

test('Revisión · Constantes y tomas independientes, también al añadir otra toma después', async () => {
  const patient = clients.alice;
  const daily = await addDoc(collection(patient, 'dailyRecords'), payload('dailyRecords', 'alice'));
  const addTake = exchangeNumber => addDoc(collection(patient, 'exchanges'),
    { ...payload('exchanges', 'alice'), dailyRecordId: daily.id, exchangeNumber });
  const first = await addTake(1);
  await updateDoc(doc(clients.nurse, first.path), review());
  assert.equal((await getDocFromServer(daily)).get('status'), 'PENDING');
  await updateDoc(doc(clients.nurse, daily.path), review());
  const saved = (await getDocFromServer(daily)).data();
  const second = await addTake(2);
  const takes = await getDocsFromServer(clinicalQuery(clients.nurse, 'exchanges', 'alice', daily.id));
  assert.equal(takes.size, 2);
  assert.equal(takes.docs.find(d => d.id === first.id).get('status'), 'VALIDATED');
  assert.equal(takes.docs.find(d => d.id === second.id).get('status'), undefined);
  await updateDoc(doc(clients.nurse, second.path), review());
  assert.deepEqual((await getDocFromServer(daily)).data(), saved);
});

function incident(sourceType = 'DAILY_RECORD', sourceId = 'alice', dailyRecordId = 'alice') {
  return {
    patientId: fileId('alice'), sourceType, sourceId, dailyRecordId,
    createdBy: 'nurse', createdAt: serverTimestamp(), reason: 'Solicito valoración.', status: 'OPEN',
  };
}

const incidentId = data => data.sourceType + '_' + data.sourceId;
const incidentRef = (uid, data) => doc(clients[uid], 'incidents', incidentId(data));
const incidentList = uid => query(collection(clients[uid], 'incidents'), where('patientId', '==', fileId('alice')));
const send = data => setDoc(incidentRef('nurse', data), data);

async function newSource(type) {
  const daily = await addDoc(collection(clients.alice, 'dailyRecords'), payload('dailyRecords', 'alice'));
  if (type === 'DAILY_RECORD') return incident(type, daily.id, daily.id);
  const take = await addDoc(collection(clients.alice, 'exchanges'),
    { ...payload('exchanges', 'alice'), dailyRecordId: daily.id });
  return incident(type, take.id, daily.id);
}

for (const type of ['DAILY_RECORD', 'EXCHANGE']) {
  for (const validated of [false, true]) {
    test(`Incidencias · ${type} · Derivar origen ${validated ? 'validado' : 'pendiente'} sin modificarlo`, async () => {
      const data = await newSource(type);
      const origin = doc(clients.nurse, type === 'DAILY_RECORD' ? 'dailyRecords' : 'exchanges', data.sourceId);
      if (validated) await updateDoc(origin, review());
      const original = (await getDocFromServer(origin)).data();
      const daily = doc(clients.nurse, 'dailyRecords', data.dailyRecordId);
      const before = (await getDocFromServer(daily)).data();
      await send(data);
      const saved = (await getDocFromServer(incidentRef('doctor', data))).data();
      assert.ok(saved.createdAt instanceof Timestamp);
      assert.deepEqual(saved, { ...data, createdAt: saved.createdAt });
      assert.deepEqual((await getDocFromServer(origin)).data(), original);
      assert.deepEqual((await getDocFromServer(daily)).data(), before);
      if (!validated) {
        await updateDoc(origin, review());
        assert.deepEqual((await getDocFromServer(incidentRef('nurse', data))).data(), saved);
      }
    });
  }

  test(`Incidencias · ${type} · Prohibir crear a pacientes, otros profesionales y sin sesión`, async () => {
    const data = await newSource(type);
    for (const uid of ['alice', 'guest', 'nextNurse', 'doctor', 'nextDoctor', 'noProfile']) {
      await denied(setDoc(incidentRef(uid, data), { ...data, createdBy: uid }));
    }
    for (const uid of ['inactiveNurse', 'invalidNurse', 'noProfile', 'noRole', 'wrongRole', 'doctor', 'alice']) {
      await withAssignment('nurseId', uid, () =>
        denied(setDoc(incidentRef(uid, data), { ...data, createdBy: uid })));
    }
  });

  test(`Incidencias · ${type} · Denegar falsificación, campos extra, omisiones e ID alternativo`, async () => {
    const data = await newSource(type);
    const ref = incidentRef('nurse', data);
    for (const change of [
      { createdBy: 'doctor' }, { createdAt: start }, { status: 'CLOSED' }, { sourceType: 'OTHER' },
      { nephrologistId: 'doctor' }, { extra: 'x' }, { patientId: fileId('bob') }, { patientId: 2 },
      { dailyRecordId: 'absent' }, { dailyRecordId: 'alice' }, { dailyRecordId: 'alice/other/id' },
    ]) await denied(setDoc(ref, { ...data, ...change }));
    for (const key of Object.keys(data)) {
      const partial = { ...data };
      delete partial[key];
      await denied(setDoc(ref, partial));
    }
    await denied(addDoc(collection(clients.nurse, 'incidents'), data));
    await denied(send({ ...data, sourceType: 'INVALID' }));
  });

  test(`Incidencias · ${type} · Carrera entre dos clientes y reintentos sin sobrescribir`, async () => {
    const data = await newSource(type);
    const target = incidentRef('nurse', data);
    const other = environment.authenticatedContext('nurse').firestore();
    const results = await Promise.allSettled([target, doc(other, target.path)].map((item, index) =>
      setDoc(item, { ...data, reason: 'Motivo ' + index })));
    assert.equal(results.filter(r => r.status === 'fulfilled').length, 1);
    assert.equal(results.find(r => r.status === 'rejected').reason.code, 'permission-denied');
    const saved = (await getDocFromServer(target)).data();
    assert.equal(saved.reason, 'Motivo ' + results.findIndex(r => r.status === 'fulfilled'));
    await denied(send(data));
    for (const reader of ['nurse', 'doctor', 'alice']) {
      const ref = incidentRef(reader, data);
      await denied(updateDoc(ref, { reason: 'Otro' }));
      await denied(updateDoc(ref, { status: 'CLOSED' }));
      await denied(deleteDoc(ref));
    }
    assert.deepEqual((await getDocFromServer(target)).data(), saved);
  });
}

test('Incidencias · Motivo obligatorio, visible y de hasta 1000 caracteres', async () => {
  const data = await newSource('DAILY_RECORD');
  for (const reason of [null, 1, [], '', '  \n\t ', '\u00a0\u200b', 'a'.repeat(1001)]) {
    await denied(send({ ...data, reason }));
  }
  await send({ ...data, reason: 'a'.repeat(1000) });
});

test('Incidencias · Rechazar referencias ajenas, inexistentes o inconsistentes', async () => {
  for (const id of ['bob', 'absent', 'wrongFile', 'wrongUid']) {
    await denied(send(incident('DAILY_RECORD', id, id)));
    await denied(send(incident('EXCHANGE', 'bad-' + id, id)));
  }
  for (const id of ['bob', 'absent', 'bad-bob']) await denied(send(incident('EXCHANGE', id)));
  for (const id of ['missing', 'disabled', 'bob']) {
    await denied(send({ ...incident('DAILY_RECORD', id, id), patientId: fileId(id) }));
  }
  const take = await newSource('EXCHANGE');
  await environment.withSecurityRulesDisabled(context =>
    updateDoc(doc(context.firestore(), 'exchanges', take.sourceId), { patientUid: 'bob' }));
  await denied(send(take));
});

test('Incidencias · Requerir un nefrólogo activo sin revelar su perfil', async () => {
  const data = await newSource('DAILY_RECORD');
  for (const uid of ['', 'noProfile', 'inactiveDoctor', 'nurse', 'wrongRole', 'a/b/c']) {
    await withAssignment('nephrologistId', uid, () => denied(send(data)));
  }
  await denied(getDocFromServer(doc(clients.nurse, 'users', 'doctor')));
  await send(data);
});

test('Incidencias · Consultar el ID antes y después de derivar sin abrir lecturas generales', async () => {
  for (const type of ['DAILY_RECORD', 'EXCHANGE']) {
    const data = await newSource(type);
    const id = incidentId(data);
    const lookup = uid => query(incidentList(uid), orderBy(documentId()), startAt(id), endAt(id));
    assert.ok((await getDocsFromServer(lookup('nurse'))).empty);
    await denied(getDocsFromServer(lookup('nextNurse')));
    await send(data);
    assert.deepEqual((await getDocsFromServer(lookup('nurse'))).docs.map(d => d.id), [id]);
    await denied(getDocsFromServer(lookup('nextNurse')));
  }
});

test('Incidencias · Mismo ID de origen en ambas colecciones y consulta acotada a la ficha', async () => {
  for (const data of [incident(), incident('EXCHANGE')]) {
    await send(data);
    for (const uid of ['doctor', 'nurse']) {
      const result = await getDocsFromServer(query(incidentList(uid), where(documentId(), '==', incidentId(data))));
      assert.equal(result.size, 1);
      assert.equal(result.docs[0].get('sourceType'), data.sourceType);
      const all = collection(clients[uid], 'incidents');
      await denied(getDocsFromServer(all));
      await denied(getDocsFromServer(query(all, where('createdBy', '==', 'nurse'))));
      await denied(getDocsFromServer(query(all, where('patientId', 'in', [fileId('alice'), fileId('bob')]))));
    }
    for (const uid of ['guest', 'alice', 'bob', 'nextNurse', 'nextDoctor', 'inactiveDoctor', 'noProfile']) {
      await denied(getDocFromServer(incidentRef(uid, data)));
      await denied(getDocsFromServer(incidentList(uid)));
    }
  }
});

for (const [field, previous, next, inactive] of [
  ['nurseId', 'nurse', 'nextNurse', 'inactiveNurse'],
  ['nephrologistId', 'doctor', 'nextDoctor', 'inactiveDoctor'],
]) {
  test(`Incidencias · ${field} · Cambiar asignación revoca acceso, incluido por ID`, async () => {
    const data = await newSource('DAILY_RECORD');
    await send(data);
    for (const uid of [next, inactive]) {
      await withAssignment(field, uid, async () => {
        await denied(getDocFromServer(incidentRef(previous, data)));
        await denied(getDocsFromServer(incidentList(previous)));
        if (uid === inactive) {
          await denied(getDocFromServer(incidentRef(uid, data)));
          await denied(getDocsFromServer(incidentList(uid)));
        } else {
          assert.ok((await getDocFromServer(incidentRef(uid, data))).exists());
          assert.ok((await getDocsFromServer(incidentList(uid))).docs.some(d => d.id === incidentId(data)));
          if (field === 'nurseId') {
            const another = await newSource('DAILY_RECORD');
            await denied(send(another));
            await setDoc(incidentRef(uid, another), { ...another, createdBy: uid });
          }
        }
      });
    }
  });
}

test('T13 · La incidencia y sus dos registros cambian juntos de nefrólogo', async () => {
  const data = await newSource('EXCHANGE');
  await send(data);
  const sources = uid => [
    incidentRef(uid, data),
    doc(clients[uid], 'dailyRecords', data.dailyRecordId),
    doc(clients[uid], 'exchanges', data.sourceId),
  ];
  for (const ref of sources('doctor')) {
    assert.ok((await getDocFromServer(ref)).exists());
    await denied(updateDoc(ref, { status: 'VALIDATED' }));
    await denied(deleteDoc(ref));
  }
  await withAssignment('nephrologistId', 'nextDoctor', async () => {
    for (const ref of sources('doctor')) await denied(getDocFromServer(ref));
    for (const ref of sources('nextDoctor')) assert.ok((await getDocFromServer(ref)).exists());
  });
});

function resolution(resolvedBy = 'doctor', resolutionNotes = 'Valoración ficticia') {
  return { status: 'RESOLVED', resolvedBy, resolvedAt: serverTimestamp(), resolutionNotes };
}

for (const type of ['DAILY_RECORD', 'EXCHANGE']) {
  test(`T14 · ${type} · Resolver una vez y consultar desde enfermería sin cambiar revisiones`, async () => {
    const data = await newSource(type);
    const daily = doc(clients.nurse, 'dailyRecords', data.dailyRecordId);
    const source = type === 'EXCHANGE' ? doc(clients.nurse, 'exchanges', data.sourceId) : daily;
    await updateDoc(daily, review());
    await send(data);
    const ref = incidentRef('doctor', data);
    const original = (await getDocFromServer(ref)).data();
    const recordsBefore = await Promise.all([daily, source].map(getDocFromServer));
    const change = resolution('doctor', 'á'.repeat(1000));
    await updateDoc(ref, change);
    const saved = (await getDocFromServer(ref)).data();
    assert.ok(saved.resolvedAt instanceof Timestamp);
    assert.deepEqual(saved, { ...original, ...change, resolvedAt: saved.resolvedAt });
    const list = await getDocsFromServer(incidentList('nurse'));
    assert.deepEqual(list.docs.find(item => item.id === ref.id).data(), saved);
    for (const record of recordsBefore) {
      assert.deepEqual((await getDocFromServer(record.ref)).data(), record.data());
    }
    await denied(getDocFromServer(incidentRef('alice', data)));
    for (const uid of ['doctor', 'nurse', 'alice']) {
      const target = incidentRef(uid, data);
      await denied(updateDoc(target, { status: 'OPEN' }));
      await denied(updateDoc(target, resolution(uid)));
      await denied(updateDoc(target, { resolutionNotes: 'Sustitución' }));
      await denied(setDoc(target, data));
      await denied(deleteDoc(target));
    }
    assert.deepEqual((await getDocFromServer(ref)).data(), saved);
  });
}

test('T14 · Solo el nefrólogo activo de la asignación vigente puede resolver', async () => {
  const data = await newSource('EXCHANGE');
  await send(data);
  const attempt = uid => updateDoc(incidentRef(uid, data), resolution(uid));
  for (const uid of ['guest', 'alice', 'nurse', 'nextDoctor', 'nextNurse']) await denied(attempt(uid));
  for (const uid of ['inactiveDoctor', 'noRole', 'wrongRole', 'noProfile', 'nurse']) {
    await withAssignment('nephrologistId', uid, () => denied(attempt(uid)));
  }
  await withAssignment('nephrologistId', 'nextDoctor', async () => {
    await denied(attempt('doctor'));
    await attempt('nextDoctor');
  });
  assert.equal((await getDocFromServer(incidentRef('nurse', data))).get('resolvedBy'), 'nextDoctor');
});

test('T14 · Proteger los campos originales, exigir UID, hora del servidor y texto visible', async () => {
  const data = await newSource('DAILY_RECORD');
  await send(data);
  const ref = incidentRef('doctor', data);
  for (const field of Object.keys(data).filter(key => key !== 'status')) {
    for (const value of [deleteField(), 'otro']) {
      await denied(updateDoc(ref, { ...resolution(), [field]: value }));
    }
  }
  for (const field of Object.keys(resolution())) {
    const partial = resolution();
    delete partial[field];
    await denied(updateDoc(ref, partial));
  }
  for (const change of [{ resolvedBy: 'nextDoctor' }, { resolvedAt: start }, { extra: 1 }, { status: 'OTHER' }]) {
    await denied(updateDoc(ref, { ...resolution(), ...change }));
  }
  for (const notes of [null, 1, [], '', '  \n\t ', '\u00a0\u200b', 'a'.repeat(1001)]) {
    await denied(updateDoc(ref, resolution('doctor', notes)));
  }
  assert.equal((await getDocFromServer(ref)).get('status'), 'OPEN');
  await updateDoc(ref, resolution());
});

test('T14 · No sobrescribir una resolución parcial o un estado desconocido', async () => {
  for (const change of [{ resolvedAt: null }, { resolutionNotes: 'Anterior' }, { resolvedBy: 'doctor' }, { status: 'OTHER' }]) {
    const data = await newSource('DAILY_RECORD');
    await send(data);
    const ref = incidentRef('doctor', data);
    await environment.withSecurityRulesDisabled(ctx => updateDoc(doc(ctx.firestore(), ref.path), change));
    await denied(updateDoc(ref, resolution()));
  }
});

test('T14 · Dos clientes simultáneos y un reintento conservan la primera resolución', async () => {
  const data = await newSource('EXCHANGE');
  await send(data);
  const ref = incidentRef('doctor', data);
  const other = environment.authenticatedContext('doctor').firestore();
  const results = await Promise.allSettled([ref, doc(other, ref.path)].map((item, index) =>
    updateDoc(item, resolution('doctor', 'Nota ' + index))));
  assert.equal(results.filter(r => r.status === 'fulfilled').length, 1);
  assert.equal(results.find(r => r.status === 'rejected').reason.code, 'permission-denied');
  const saved = (await getDocFromServer(ref)).data();
  assert.equal(saved.resolutionNotes, 'Nota ' + results.findIndex(r => r.status === 'fulfilled'));
  await denied(updateDoc(ref, resolution('doctor', saved.resolutionNotes)));
  assert.deepEqual((await getDocFromServer(incidentRef('nurse', data))).data(), saved);
});

// T-18.2 · Datos sintéticos para probar tipos, sin significado terapéutico.
const ids = Object.fromEntries(["first","second","v1","v2","v3","base","a","b","five","two"].map(key => [key, crypto.randomUUID()]));

function prescription(versionId, previousVersionId = null) {
  return {
    versionId, previousVersionId, createdBy: 'doctor', effectiveAt: serverTimestamp(),
    exchangesPerDay: 4, infusionVolumeMl: 1.5, solutionType: 'Prueba', dwellHours: 0.5,
  };
}

function prescriptionRefs(db, id = fileId('alice')) {
  const patient = doc(db, 'patients', id);
  return {
    current: doc(patient, 'prescriptions/current'),
    versions: collection(patient, 'prescriptionVersions'),
  };
}

function notice(data, patientId) {
  return {
    type: data.previousVersionId == null ? 'PRESCRIPTION_CREATED' : 'PRESCRIPTION_UPDATED',
    patientId, sourceId: data.versionId ?? 'missing', createdAt: serverTimestamp(), readAt: null,
  };
}

function noticeRef(db, uid, versionId) {
  return doc(db, 'users', uid, 'notifications', 'prescription_' + versionId);
}

function publish(db, data, id = fileId('alice'), copy = data, uid = id === fileId('alice') ? 'alice' : id) {
  const { current, versions } = prescriptionRefs(db, id);
  const batch = writeBatch(db);
  batch.set(current, data);
  batch.set(doc(versions, data.versionId || 'missing-id'), copy);
  batch.set(noticeRef(db, uid, data.versionId), notice(data, id));
  return batch.commit();
}

async function newLinkedFile(id) {
  await environment.withSecurityRulesDisabled(context =>
    Promise.all([
      setDoc(doc(context.firestore(), 'patients', id), { ...team, uid: id, accountActivated: true }),
      setDoc(doc(context.firestore(), 'users', id), { active: true, role: 'PATIENT', patientId: id }),
    ]));
}

test('Pautas · acceso por perfil, ficha activa y asignación vigente', async () => {
  const data = prescription(ids.first);
  for (const uid of ['alice', 'bob', 'nurse', 'nextDoctor', 'nextNurse', 'guest', 'noProfile']) {
    await denied(publish(clients[uid], { ...data, createdBy: uid }));
  }
  await denied(publish(clients.doctor, data, fileId('disabled')));
  await denied(publish(clients.doctor, data, fileId('bob')));
  await publish(clients.doctor, data);
  for (const uid of ['doctor', 'alice', 'nurse', 'bob', 'nextDoctor', 'nextNurse', 'guest', 'noProfile']) {
    const { current, versions } = prescriptionRefs(clients[uid]);
    if (['doctor', 'alice', 'nurse'].includes(uid)) {
      assert.equal((await getDocFromServer(current)).data().versionId, ids.first);
    } else {
      await denied(getDocFromServer(current));
    }
    await denied(getDocsFromServer(current.parent));
    if (uid !== 'doctor') {
      await denied(getDocFromServer(doc(versions, ids.first)));
      await denied(getDocsFromServer(versions));
      await denied(publish(clients[uid], { ...prescription(ids.second, ids.first), createdBy: uid }));
    }
  }
  await withAssignment('nephrologistId', 'inactiveDoctor', async () => {
    await denied(getDocFromServer(prescriptionRefs(clients.inactiveDoctor).current));
    await denied(publish(clients.inactiveDoctor, { ...prescription(ids.second, ids.first), createdBy: 'inactiveDoctor' }));
  });
  await withAssignment('nephrologistId', 'nextDoctor', async () => {
    await denied(getDocsFromServer(prescriptionRefs(clients.doctor).versions));
    await denied(publish(clients.doctor, prescription(ids.second, ids.first)));
    await publish(clients.nextDoctor, { ...prescription(ids.second, ids.first), createdBy: 'nextDoctor' });
    assert.equal((await getDocsFromServer(prescriptionRefs(clients.nextDoctor).versions)).size, 2);
  });
  await withAssignment('nurseId', 'nextNurse', async () => {
    await denied(getDocFromServer(prescriptionRefs(clients.nurse).current));
    await getDocFromServer(prescriptionRefs(clients.nextNurse).current);
  });
});

test('Pautas · campos obligatorios, tipos, autor y fecha', async () => {
  const id = 'invalidPrescription';
  await newLinkedFile(id);
  const data = prescription(ids.v1);
  for (const key of Object.keys(data)) {
    const partial = { ...data };
    delete partial[key];
    await denied(publish(clients.doctor, partial, id));
  }
  for (const fields of [
    { previousVersionId: 'old' }, { createdBy: 'alice' }, { effectiveAt: start }, { extra: true },
    { exchangesPerDay: 0 }, { exchangesPerDay: 1.5 }, { infusionVolumeMl: -1 }, { infusionVolumeMl: Infinity },
    { dwellHours: 0 }, { dwellHours: '1' }, { solutionType: '  ' }, { solutionType: 1 },
    { diet: null }, { physicalActivity: false }, { catheterCare: [] },
  ]) await denied(publish(clients.doctor, { ...data, ...fields }, id));
  await publish(clients.doctor, { ...data, diet: '', physicalActivity: 'Prueba', catheterCare: 'Prueba' }, id);
});

test('Pautas · trío atómico, versiones encadenadas e historial inmutable', async () => {
  const id = 'atomicPrescription';
  await newLinkedFile(id);
  const db = clients.doctor;
  const { current, versions } = prescriptionRefs(db, id);
  const first = prescription(ids.v1);
  const ref = doc(versions, ids.v1);
  await denied(setDoc(current, first));
  await denied(setDoc(ref, first));
  await denied(publish(db, first, id, { ...first, diet: 'Otra' }));
  await publish(db, first, id);
  const original = (await getDocFromServer(ref)).data();
  assert.ok(original.effectiveAt instanceof Timestamp);
  assert.deepEqual((await getDocFromServer(current)).data(), original);
  const second = prescription(ids.v2, ids.v1);
  await denied(setDoc(current, second));
  await denied(setDoc(doc(versions, ids.v2), second));
  await denied(publish(db, prescription(ids.v2), id));
  await denied(publish(db, second, id, { ...second, versionId: ids.v3 }));
  await publish(db, second, id);
  await denied(publish(db, prescription(ids.v1, ids.v2), id));
  await denied(updateDoc(ref, { diet: 'Cambio' }));
  await denied(deleteDoc(ref));
  await denied(deleteDoc(current));
  assert.deepEqual((await getDocFromServer(ref)).data(), original);
  assert.equal((await getDocFromServer(current)).data().previousVersionId, ids.v1);
});

test('Pautas · solo una edición concurrente puede suceder a la misma versión', async () => {
  const id = 'concurrentPrescription';
  await newLinkedFile(id);
  await publish(clients.doctor, prescription(ids.base), id);
  const results = await Promise.allSettled([ids.a, ids.b].map(key =>
    publish(environment.authenticatedContext('doctor').firestore(), prescription(key, ids.base), id)));
  assert.equal(results.filter(r => r.status === 'fulfilled').length, 1);
  assert.equal(results.find(r => r.status === 'rejected').reason.code, 'permission-denied');
  const { current, versions } = prescriptionRefs(clients.doctor, id);
  const winner = (await getDocFromServer(current)).data();
  assert.equal(winner.previousVersionId, ids.base);
  assert.equal((await getDocsFromServer(versions)).size, 2);
  assert.deepEqual((await getDocFromServer(doc(versions, winner.versionId))).data(), winner);
});

test('Líquidos · vigencia al inicio, cambio de pauta y conservación de la toma', async () => {
  const { current } = prescriptionRefs(clients.alice);
  const prior = (await getDocFromServer(current)).get('versionId');
  await publish(clients.doctor, { ...prescription(ids.five, prior), exchangesPerDay: 5 });
  const at = (await getDocFromServer(current)).get('effectiveAt');
  const create = fields => addDoc(collection(clients.alice, 'exchanges'), {
    ...payload('exchanges', 'alice'), startedAt: at, endedAt: at, exchangeNumber: 5, ...fields,
  });
  const ref = await create({ prescriptionVersionId: ids.five });
  const original = (await getDocFromServer(ref)).data();
  assert.equal(original.drainedVolumeMl, 1800.5);
  await denied(create({ exchangeNumber: 6, prescriptionVersionId: ids.five }));
  await denied(create({ exchangeNumber: 6 }));
  for (const prescriptionVersionId of [prior, null, 'foreign', 1]) await denied(create({ prescriptionVersionId }));
  const earlier = Timestamp.fromMillis(Math.floor(at.toMillis()) - 1);
  await denied(create({ startedAt: earlier, prescriptionVersionId: ids.five }));
  await create({ startedAt: earlier, exchangeNumber: 8 });
  const future = Timestamp.fromMillis(Date.now() + 86400000);
  await denied(create({ startedAt: future, endedAt: future, prescriptionVersionId: ids.five }));
  await publish(clients.doctor, { ...prescription(ids.two, ids.five), exchangesPerDay: 2 });
  const next = (await getDocFromServer(current)).get('effectiveAt');
  await denied(create({ prescriptionVersionId: ids.five }));
  await denied(create({ prescriptionVersionId: ids.two, exchangeNumber: 1 }));
  await create({ exchangeNumber: 5 });
  const latest = { startedAt: next, endedAt: next, prescriptionVersionId: ids.two };
  await create({ ...latest, exchangeNumber: 2 });
  await denied(create({ ...latest, exchangeNumber: 3 }));
  await denied(updateDoc(ref, { prescriptionVersionId: ids.two }));
  await denied(getDocFromServer(doc(clients.bob, ref.path)));
  assert.deepEqual((await getDocFromServer(ref)).data(), original);
});

test('Avisos · exigir las tres escrituras, destinatario, vínculo y campos exactos', async () => {
  const id = 'noticeAtomic';
  await newLinkedFile(id);
  const db = clients.doctor;
  const { current, versions } = prescriptionRefs(db, id);
  const data = prescription(ids.first);
  const version = doc(versions, ids.first);
  const ref = noticeRef(db, id, ids.first);
  const fields = notice(data, id);
  await denied(setDoc(ref, fields));
  await denied(writeBatch(db).set(current, data).set(version, data).commit());
  await denied(writeBatch(db).set(current, data).set(ref, fields).commit());
  await denied(writeBatch(db).set(version, data).set(ref, fields).commit());
  await denied(publish(db, data, id, data, 'bob'));
  await denied(publish(db, prescription('texto'), id));
  for (const change of [
    { type: 'PRESCRIPTION_UPDATED' }, { type: 'CHAT' }, { patientId: fileId('bob') },
    { sourceId: ids.second }, { createdAt: start }, { readAt: serverTimestamp() }, { text: 'extra' },
  ]) await denied(writeBatch(db).set(current, data).set(version, data)
    .set(ref, { ...fields, ...change }).commit());
  const profile = patch => environment.withSecurityRulesDisabled(ctx =>
    updateDoc(doc(ctx.firestore(), 'users', id), patch));
  await profile({ active: false });
  await denied(publish(db, data, id));
  await profile({ active: true, patientId: fileId('alice') });
  await denied(publish(db, data, id));
  await profile({ patientId: id });
  assert.equal((await getDocFromServer(current)).exists(), false);
  assert.equal((await getDocFromServer(version)).exists(), false);
  await publish(db, data, id);
  const patient = environment.authenticatedContext(id).firestore();
  const own = doc(patient, ref.path);
  assert.deepEqual((await getDocFromServer(own)).data(), {
    ...fields, createdAt: (await getDocFromServer(current)).get('effectiveAt'),
  });
  await profile({ active: false });
  await denied(getDocFromServer(own));
  await denied(updateDoc(own, { readAt: serverTimestamp() }));
});

test('Avisos · transacción, lectura privada, marcado único y reintento tras edición', async () => {
  const id = 'noticeRetry';
  await newLinkedFile(id);
  const db = clients.doctor;
  const patient = environment.authenticatedContext(id).firestore();
  const { current, versions } = prescriptionRefs(db, id);
  const own = noticeRef(patient, id, ids.first);
  const list = client => getDocsFromServer(query(collection(client, 'users', id, 'notifications'),
    where('patientId', '==', id)));
  const save = data => runTransaction(db, async tx => {
    const uid = (await tx.get(doc(db, 'patients', id))).get('uid');
    const version = doc(versions, data.versionId);
    const saved = await tx.get(version);
    if (saved.exists()) {
      assert.deepEqual(saved.data(), { ...data, effectiveAt: saved.get('effectiveAt') });
      return;
    }
    const latest = await tx.get(current);
    assert.equal(latest.get('versionId') ?? null, data.previousVersionId);
    tx.set(version, data);
    tx.set(current, data);
    tx.set(noticeRef(db, uid, data.versionId), notice(data, id));
  });
  const first = prescription(ids.first);
  await save(first);
  for (const client of [clients.alice, db, clients.nurse, clients.guest]) {
    const other = doc(client, own.path);
    await denied(getDocFromServer(other));
    await denied(list(client));
    await denied(updateDoc(other, { readAt: serverTimestamp() }));
    await denied(deleteDoc(other));
  }
  await denied(getDocsFromServer(own.parent));
  await denied(updateDoc(own, { readAt: start }));
  for (const change of [{ type: 'CHAT' }, { sourceId: ids.second }, { patientId: 'other' },
    { createdAt: start }, { extra: true }, { type: deleteField() }]) {
    await denied(updateDoc(own, { ...change, readAt: serverTimestamp() }));
  }
  await updateDoc(own, { readAt: serverTimestamp() });
  const read = (await getDocFromServer(own)).data();
  assert.ok(read.readAt instanceof Timestamp);
  await denied(updateDoc(own, { readAt: null }));
  await denied(updateDoc(own, { readAt: serverTimestamp() }));
  await denied(deleteDoc(own));
  await save(first);
  await denied(publish(db, first, id));
  const edit = prescription(ids.second, ids.first);
  await save(edit);
  await save(first);
  await denied(publish(db, prescription(ids.v3, ids.first), id));
  assert.equal((await list(patient)).size, 2);
  assert.deepEqual((await getDocFromServer(own)).data(), read);
  const latest = (await getDocFromServer(current)).data();
  assert.equal(latest.versionId, ids.second);
  assert.deepEqual((await getDocFromServer(noticeRef(patient, id, ids.second))).data(),
    { ...notice(edit, id), createdAt: latest.effectiveAt });
});

// Citas · cada escenario tiene su propia ficha y bandeja.
const futureVisit = Timestamp.fromMillis(Date.now() + 86400000);
const pastVisit = Timestamp.fromMillis(Date.now() - 86400000);

async function appointmentCase() {
  const patientId = crypto.randomUUID();
  await newLinkedFile(patientId);
  const patient = environment.authenticatedContext(patientId).firestore();
  const id = crypto.randomUUID();
  const ref = db => doc(db, 'patients', patientId, 'appointments', id);
  const inbox = db => collection(db, 'users', patientId, 'notifications');
  const key = revision => 'appointment_' + id + '_' + revision;
  const create = (author = 'doctor') => ({
    scheduledAt: futureVisit, reason: 'Consulta', location: 'Sala A', notes: '',
    createdBy: author, createdAt: serverTimestamp(), status: 'SCHEDULED',
    updatedBy: author, updatedAt: serverTimestamp(), revisionId: crypto.randomUUID(),
  });
  const change = (fields = {}) => ({
    updatedBy: 'doctor', updatedAt: serverTimestamp(), revisionId: crypto.randomUUID(), ...fields,
  });
  const event = type => ({
    type: 'APPOINTMENT_' + type, patientId, sourceId: id, createdAt: serverTimestamp(), readAt: null,
  });
  function save(data, type, db = clients.doctor, override = {}, noticeId = key(data.revisionId)) {
    const batch = writeBatch(db);
    if (type === 'CREATED') batch.set(ref(db), data);
    else batch.update(ref(db), data);
    if (type) batch.set(doc(inbox(db), noticeId), { ...event(type), ...override });
    return batch.commit();
  }
  const assign = fields => environment.withSecurityRulesDisabled(ctx =>
    updateDoc(doc(ctx.firestore(), 'patients', patientId), fields));
  return { patientId, patient, ref, inbox, key, create, change, event, save, assign };
}

test('Citas · perfiles, consulta por ficha, vínculo y reasignación', async () => {
  const { patientId, patient, ref, create, save, change, assign } = await appointmentCase();
  for (const uid of ['guest', 'alice', 'nurse', 'nextDoctor', 'inactiveDoctor']) {
    await denied(save(create(uid), 'CREATED', clients[uid]));
  }
  await save(create(), 'CREATED');
  for (const db of [patient, clients.doctor, clients.nurse]) {
    assert.ok((await getDocFromServer(ref(db))).exists());
    assert.equal((await getDocsFromServer(query(ref(db).parent, where('status', '==', 'SCHEDULED'),
      where('scheduledAt', '>=', Timestamp.now()), orderBy('scheduledAt'), limit(1)))).size, 1);
  }
  for (const db of [clients.guest, clients.alice, clients.nextNurse, clients.nextDoctor, clients.noProfile]) {
    await denied(getDocFromServer(ref(db)));
    await denied(getDocsFromServer(ref(db).parent));
  }
  for (const [db, updatedBy] of [[patient, patientId], [clients.nurse, 'nurse']]) {
    await denied(save(change({ updatedBy, notes: 'Cambio' }), 'UPDATED', db));
  }
  await assign({ nurseId: 'nextNurse', nephrologistId: 'nextDoctor' });
  await denied(getDocFromServer(ref(clients.nurse)));
  await denied(getDocFromServer(ref(clients.doctor)));
  await denied(save(change({ notes: 'Cambio' }), 'UPDATED'));
  await getDocFromServer(ref(clients.nextNurse));
  await save(change({ updatedBy: 'nextDoctor', notes: 'Cambio' }), 'UPDATED', clients.nextDoctor);
  await assign({ nephrologistId: 'inactiveDoctor' });
  await denied(getDocFromServer(ref(clients.inactiveDoctor)));
  await denied(save(change({ updatedBy: 'inactiveDoctor', notes: 'Cambio' }), 'UPDATED', clients.inactiveDoctor));
  await assign({ ...team, accountActivated: false });
  await denied(getDocFromServer(ref(patient)));
  await denied(getDocFromServer(ref(clients.nurse)));
  await assign({ accountActivated: true });
  await environment.withSecurityRulesDisabled(ctx =>
    updateDoc(doc(ctx.firestore(), 'users', patientId), { active: false }));
  await denied(save(change({ notes: 'Otro' }), 'UPDATED'));
  await denied(getDocFromServer(ref(patient)));
  await environment.withSecurityRulesDisabled(ctx =>
    updateDoc(doc(ctx.firestore(), 'users', patientId), { active: true }));
  await assign({ ...team, uid: 'bob' });
  await denied(getDocFromServer(ref(patient)));
  await denied(getDocFromServer(ref(clients.doctor)));
  await denied(save(change({ notes: 'Otro' }), 'UPDATED'));
});

test('Citas · esquema, autoría, marcas, edición futura, revisión y cancelación anticipada', async () => {
  const { patientId, patient, ref, inbox, create, change, save } = await appointmentCase();
  for (const invalid of [
    { scheduledAt: pastVisit }, { scheduledAt: 123 }, { reason: '  ' }, { location: '\u200b' },
    { reason: 'a'.repeat(201) }, { location: 'a'.repeat(201) }, { notes: 'a'.repeat(1001) },
    { notes: null }, { createdBy: 'nurse' }, { updatedBy: 'nurse' }, { revisionId: 'bad' },
    { createdAt: pastVisit }, { updatedAt: pastVisit }, { status: 'COMPLETED' }, { patientId: 'other' },
  ]) await denied(save({ ...create(), ...invalid }, 'CREATED'));
  const initial = create();
  await save(initial, 'CREATED');
  await denied(deleteDoc(ref(clients.doctor)));
  for (const fields of [{}, { scheduledAt: pastVisit }, { notes: 'x', createdBy: 'nurse' },
    { notes: 'x', createdAt: pastVisit }, { notes: deleteField() }, { notes: 'x', revisionId: initial.revisionId }]) {
    await denied(save(change(fields), 'UPDATED'));
  }
  const edit = change({ reason: 'a'.repeat(200), location: 'b'.repeat(200), notes: 'c'.repeat(1000) });
  await save(edit, 'UPDATED');
  await denied(save(change({ revisionId: initial.revisionId, notes: 'Repetida' }), 'UPDATED'));
  await denied(save(change({ status: 'COMPLETED' })));
  await denied(save(change({ status: 'CANCELLED', notes: 'Cambio' }), 'CANCELLED'));
  await save(change({ status: 'CANCELLED' }), 'CANCELLED');
  await denied(save(change({ status: 'SCHEDULED' }), 'UPDATED'));
  assert.equal((await getDocFromServer(ref(patient))).data().status, 'CANCELLED');
  assert.equal((await getDocsFromServer(query(inbox(patient), where('patientId', '==', patientId)))).size, 3);
});

test('Citas · vencida, cancelación tardía y realización sin aviso', async () => {
  for (const status of ['COMPLETED', 'CANCELLED']) {
    const { patientId, patient, ref, inbox, create, change, save } = await appointmentCase();
    await environment.withSecurityRulesDisabled(ctx =>
      setDoc(ref(ctx.firestore()), { ...create(), scheduledAt: pastVisit }));
    await denied(save(change({ scheduledAt: futureVisit }), 'UPDATED'));
    const update = change({ status });
    await denied(save(update, 'UPDATED'));
    if (status === 'COMPLETED') {
      await denied(save(update, 'COMPLETED'));
      await denied(save({ ...update, reason: 'Cambio' }));
      await save(update);
    } else {
      await denied(save(update));
      await save(update, 'CANCELLED');
    }
    assert.equal((await getDocsFromServer(query(inbox(patient), where('patientId', '==', patientId)))).size, status === 'COMPLETED' ? 0 : 1);
    assert.equal((await getDocFromServer(ref(patient))).data().status, status);
    await denied(save(change({ status: 'SCHEDULED', scheduledAt: futureVisit }), 'UPDATED'));
    await denied(deleteDoc(ref(clients.doctor)));
  }
});

test('Citas · atomicidad, claves y marcado único de avisos', async () => {
  const { patientId, patient, ref, inbox, key, create, change, save, event } = await appointmentCase();
  const db = clients.doctor;
  const data = create();
  const name = key(data.revisionId);
  const notice = doc(inbox(db), name);
  await denied(setDoc(ref(db), data));
  await denied(setDoc(notice, event('CREATED')));
  const wrongRecipient = writeBatch(db);
  wrongRecipient.set(ref(db), data);
  wrongRecipient.set(doc(db, 'users', 'alice', 'notifications', name), event('CREATED'));
  await denied(wrongRecipient.commit());
  const duplicate = writeBatch(db);
  duplicate.set(ref(db), data);
  duplicate.set(notice, event('CREATED'));
  duplicate.set(doc(inbox(db), key(crypto.randomUUID())), event('CREATED'));
  await denied(duplicate.commit());
  for (const invalid of [{ type: 'APPOINTMENT_UPDATED' }, { patientId: 'file-alice' },
    { sourceId: crypto.randomUUID() }, { readAt: serverTimestamp() }, { createdAt: pastVisit },
    { reason: 'Texto' }, { type: 'PRESCRIPTION_CREATED' }]) {
    await denied(save(data, 'CREATED', db, invalid));
  }
  await denied(save(data, 'CREATED', db, {}, key(crypto.randomUUID())));
  assert.equal((await getDocFromServer(ref(patient))).exists(), false);
  assert.equal((await getDocsFromServer(query(inbox(patient), where('patientId', '==', patientId)))).size, 0);
  await save(data, 'CREATED');
  await denied(setDoc(notice, event('CREATED')));
  await denied(setDoc(doc(inbox(db), key(crypto.randomUUID())), event('UPDATED')));
  await denied(updateDoc(ref(db), change({ notes: 'Sin aviso' })));
  await denied(getDocFromServer(notice));
  const own = doc(inbox(patient), name);
  assert.equal((await getDocFromServer(own)).data().type, 'APPOINTMENT_CREATED');
  await updateDoc(own, { readAt: serverTimestamp() });
  await denied(updateDoc(own, { readAt: serverTimestamp() }));
  await denied(deleteDoc(own));
});

test('Citas · dos ediciones con la misma revisión de partida solo confirman una', async () => {
  const { patientId, patient, ref, inbox, create, save, change, event, key } = await appointmentCase();
  const original = create();
  await save(original, 'CREATED');
  const db = clients.doctor;
  const edit = notes => {
    const data = change({ notes });
    return runTransaction(db, async tx => {
      const current = (await tx.get(ref(db))).data();
      if (current.revisionId !== original.revisionId) return false;
      tx.update(ref(db), data);
      tx.set(doc(inbox(db), key(data.revisionId)), event('UPDATED'));
      return true;
    });
  };
  const results = await Promise.all([edit('A'), edit('B')]);
  assert.equal(results.filter(Boolean).length, 1);
  assert.equal((await getDocFromServer(ref(patient))).data().notes, results[0] ? 'A' : 'B');
  const notices = query(inbox(patient), where('patientId', '==', patientId));
  assert.equal((await getDocsFromServer(notices)).size, 2);
});
