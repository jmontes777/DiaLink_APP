import assert from 'node:assert/strict';
import { createRequire } from 'node:module';
import { createServer } from 'node:net';
import { parseEnv, promisify } from 'node:util';
import { copyFileSync, readFileSync } from 'node:fs';
import { execFile, spawnSync } from 'node:child_process';
import { randomUUID } from 'node:crypto';
import { resolve } from 'node:path';
import { writeFileSync } from 'node:fs';
import { assertFails, initializeTestEnvironment } from '@firebase/rules-unit-testing';
import { initializeApp, deleteApp } from 'firebase/app';
import { connectAuthEmulator, getAuth, signInWithEmailAndPassword, signOut } from 'firebase/auth';
import { collection, connectFirestoreEmulator, doc, getFirestore, getDocFromServer, getDocsFromServer,
  query, where, runTransaction, serverTimestamp, Timestamp, updateDoc, writeBatch } from 'firebase/firestore';

const projectId = 'demo-dialink';
assert.equal(process.env.GCLOUD_PROJECT, projectId);
assert.equal(process.env.FIREBASE_AUTH_EMULATOR_HOST, '127.0.0.1:9099');
assert.equal(process.env.FIRESTORE_EMULATOR_HOST, '127.0.0.1:8080');
const firebaseOnly = process.argv.includes('--firebase-only');
const appointmentOnly = process.env.DIALINK_APPOINTMENT_ONLY === '1';
const doctorOnly = process.env.DIALINK_DOCTOR_ONLY === '1';
const prescriptionOnly = process.env.DIALINK_PRESCRIPTION_ONLY === '1';
const liquidOnly = process.env.DIALINK_LIQUID_ONLY === '1';
const assistantOnly = process.env.DIALINK_ASSISTANT_ONLY === '1';
const admissionOnly = process.env.DIALINK_ADMISSION_ONLY === '1';
const activationOnly = process.env.DIALINK_ACTIVATION_ONLY === '1';
assert.ok(!firebaseOnly || doctorOnly);
const adb = (...args) => {
  const result = spawnSync(process.env.DIALINK_ADB, ['-s', 'emulator-5584', ...args],
    { encoding: 'utf8', timeout: activationOnly || liquidOnly || prescriptionOnly || appointmentOnly ? 420000 : 240000 });
  assert.equal(result.status, 0, 'Fallo en ADB durante la prueba local');
  return result.stdout;
};
if (!firebaseOnly) {
  const apkDir = resolve(process.env.DIALINK_TEST_APKS);
  assert.ok(apkDir.startsWith(resolve('.cache', 'integration-')));
  assert.match(adb('emu', 'avd', 'name'), /^Pixel_8\s/);
  assert.match(adb('install', '-r', '-t', resolve(apkDir, 'debug/app-debug.apk')), /Success/);
  assert.match(adb('install', '-r', '-t', resolve(apkDir, 'androidTest/debug/app-debug-androidTest.apk')), /Success/);
  // Android 17 requiere permiso de red local para el APK temporal.
  adb('shell', 'pm', 'grant', 'com.example.dialinkapp', 'android.permission.ACCESS_LOCAL_NETWORK');
}

// Cuentas desechables. No escribir la contraseña ni los tokens en el informe.
const password = randomUUID();

// Solo en el AVD temporal. Entregar el secreto una vez, sin archivos ni argumentos.
async function runActivation(journey, args) {
  let secret = password;
  if (journey !== 'activationJourney') {
    const role = journey === 'registerDoctor' ? 'NEPHROLOGIST' : 'NURSE';
    const fromFunctions = createRequire(new URL('../functions/index.js', import.meta.url));
    const admin = fromFunctions('firebase-admin/app');
    const { inviteProfessional } = fromFunctions('./inviteProfessional');
    const keys = parseEnv(readFileSync('functions/.env.local', 'utf8'));
    process.env.IDENTITY_KEY = keys.IDENTITY_KEY;
    process.env.CODE_KEY = keys.CODE_KEY;
    const app = admin.initializeApp({ projectId });
    try {
      const invitation = await inviteProfessional('Alba', 'Prueba Local', role.toLowerCase() + '@example.invalid', role);
      assert.ok(invitation);
      secret = invitation.code;
    } finally {
      await admin.deleteApp(app);
    }
  }
  const server = createServer(socket => {
    server.close();
    socket.end(secret + '\n');
  });
  await new Promise((resolve, reject) => server.once('error', reject).listen(0, '127.0.0.1', resolve));
  let port;
  try {
    port = adb('reverse', 'tcp:0', 'tcp:' + server.address().port).trim();
    assert.match(port, /^\d+$/);
    const command = ['-s', 'emulator-5584', ...args, '-e', 'port', port,
      'com.example.dialinkapp.test/androidx.test.runner.AndroidJUnitRunner'];
    const result = await promisify(execFile)(process.env.DIALINK_ADB, command, { timeout: 420000 })
      .catch(() => { throw new Error('Error de instrumentación en ADB'); });
    return result.stdout;
  } finally {
    if (server.listening) server.close();
    if (port) adb('reverse', '--remove', 'tcp:' + port);
  }
}
async function account() {
  const email = randomUUID() + '@example.invalid';
  const response = await fetch('http://127.0.0.1:9099/identitytoolkit.googleapis.com/v1/accounts:signUp?key=demo-dialink-only', {
    method: 'POST', redirect: 'error', headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ email, password, returnSecureToken: true }),
  });
  assert.ok(response.ok, 'Error al crear el usuario local');
  const { localId } = await response.json();
  assert.ok(localId);
  return { uid: localId, email };
}

const patient = await account();
const other = await account();
const nurse = await account();
const doctor = await account();
const teamNurse = await account();
const emptyNurse = await account();
const inactiveNurse = await account();
const recordsOnly = process.env.DIALINK_RECORDS_ONLY === '1';
// M-01: modo independiente para el historial del paciente (solo lectura).
const historyOnly = process.env.DIALINK_HISTORY_ONLY === '1';
assert.ok([recordsOnly, historyOnly, doctorOnly, prescriptionOnly, liquidOnly, admissionOnly, activationOnly,
  assistantOnly, appointmentOnly].filter(Boolean).length <= 1, 'Elige un solo modo de integración');
assert.ok(!appointmentOnly || !firebaseOnly, 'La prueba de FirestoreRepo requiere el AVD');
const secondDoctor = doctorOnly ? await account() : null;
const doctorApp = doctorOnly ? initializeApp({ projectId, apiKey: 'demo-dialink-only' }, 'doctor-test') : null;
const env = await initializeTestEnvironment({ projectId, firestore: { host: '127.0.0.1', port: 8080 } });
try {
  await env.withSecurityRulesDisabled(async context => {
    const db = context.firestore();
    const batch = writeBatch(db);
    const now = Timestamp.now();
    batch.set(doc(db, 'users', nurse.uid), { role: 'NURSE', active: true });
    batch.set(doc(db, 'users', doctor.uid), { role: 'NEPHROLOGIST', active: true });
    if (doctorOnly) {
      batch.set(doc(db, 'users', secondDoctor.uid), { role: 'NEPHROLOGIST', active: true, name: 'Elena' });
    }
    batch.set(doc(db, 'users', teamNurse.uid), { role: 'NURSE', active: true, name: 'Marta' });
    batch.set(doc(db, 'users', emptyNurse.uid), { role: 'NURSE', active: true, name: 'Sara' });
    batch.set(doc(db, 'users', inactiveNurse.uid), { role: 'NURSE', active: false });
    for (const [id, name, surname, accountActivated] of [
      ['DL-001', 'Lucía', 'Vega Ríos', true],
      ['DL-002', 'Álvaro', 'Álvarez Gil', true],
      ['DL-003', 'Carmen', 'Molina Pérez', true],
      ['DL-004', 'Cuenta', 'Sin activar', false],
    ]) {
      const uid = randomUUID();
      batch.set(doc(db, 'patients', id), {
        uid, name, surname, nurseId: prescriptionOnly && id === 'DL-003' ? nurse.uid : teamNurse.uid, accountActivated,
        ...((recordsOnly || doctorOnly || prescriptionOnly) && id === 'DL-003' ? { nephrologistId: doctor.uid } : {}),
      });
      if (recordsOnly && id === 'DL-003') {
        const owner = { patientId: id, patientUid: uid };
        for (const [index, dailyRecordId] of ['first', 'second', 'latest'].entries()) {
          // La última toma termina antes de la revisión, igual que las de días anteriores.
          const time = Timestamp.fromMillis(now.toMillis() - 3600000 - (2 - index) * 86400000);
          batch.set(doc(db, 'dailyRecords', dailyRecordId), {
            ...owner, createdAt: time, recordedAt: time, weightKg: 61.5 + index,
            systolic: 123, diastolic: 78, orificeStatus: 'MEDIUM', ...(index ? { status: 'PENDING' } : {}),
            notes: index ? 'Ejemplo ' + index : '',
          });
          if (index) {
            batch.set(doc(db, 'exchanges', 'take-' + index), {
              ...owner, dailyRecordId, createdAt: time, startedAt: time,
              endedAt: Timestamp.fromMillis(time.toMillis() + 600000),
              exchangeNumber: index, drainedVolumeMl: 100.5 + index, appearance: 'CLEAR',
            });
          }
        }
      }
    }
    for (const [id, user] of [['patient001', patient], ['patient002', other]]) {
      batch.set(doc(db, 'users', user.uid), { role: 'PATIENT', active: true, patientId: id });
      batch.set(doc(db, 'patients', id), {
        ...user, name: 'Paciente', surname: doctorOnly && user === other ? 'Externo' : 'Ficticio', phone: '000000000',
        birthDate: Timestamp.fromMillis(0),
        nurseId: user === patient ? nurse.uid : 'demo-other-nurse',
        nephrologistId: user === patient ? doctor.uid : secondDoctor?.uid ?? 'demo-other-doctor',
        accountActivated: true, createdAt: now,
      });
    }
    batch.set(doc(db, 'dailyRecords', 'foreign'), {
      patientUid: other.uid, patientId: 'patient002', createdAt: now, recordedAt: now,
      weightKg: 70, systolic: 120, diastolic: 80, orificeStatus: 'GOOD', status: 'PENDING',
    });
    if (appointmentOnly) {
      batch.set(doc(db, 'patients/patient001/appointments', randomUUID()), {
        scheduledAt: Timestamp.fromMillis(now.toMillis() - 60000), reason: 'Prueba', location: 'Sala',
        notes: '', status: 'SCHEDULED', createdBy: doctor.uid, createdAt: now,
        updatedBy: doctor.uid, updatedAt: now, revisionId: randomUUID(),
      });
      // Una clave ocupada debe impedir también el alta de la cita.
      const key = 'appointment_11111111-1111-4111-8111-111111111111_22222222-2222-4222-8222-222222222222';
      batch.set(doc(db, 'users', patient.uid, 'notifications', key), { fixture: true });
    }
    if (historyOnly || doctorOnly) {
      // Datos ficticios del historial: validado, antiguo sin status y pendiente.
      const owner = { patientUid: patient.uid, patientId: 'patient001' };
      const day = days => Timestamp.fromMillis(now.toMillis() - days * 86400000);
      const review = notes => ({ status: 'VALIDATED', reviewedBy: nurse.uid, reviewedAt: day(0.5), nurseNotes: notes });
      batch.set(doc(db, 'dailyRecords', 'h-old'), {
        ...owner, createdAt: day(3), recordedAt: day(3), weightKg: 68.5, systolic: 118, diastolic: 76,
        orificeStatus: 'GOOD', notes: 'Nota ficticia antigua', ...review('Revisión ficticia de las constantes'),
      });
      batch.set(doc(db, 'dailyRecords', 'h-mid'), {
        ...owner, createdAt: day(2), recordedAt: day(2), weightKg: 69.5, systolic: 121, diastolic: 79,
        orificeStatus: 'MEDIUM',
      });
      batch.set(doc(db, 'dailyRecords', 'h-new'), {
        ...owner, createdAt: day(1), recordedAt: day(1), weightKg: 70.5, systolic: 122, diastolic: 80,
        orificeStatus: 'BAD', status: 'PENDING',
      });
      const take = (dailyRecordId, startDays, number, volume, appearance) => ({
        ...owner, dailyRecordId, createdAt: day(startDays), startedAt: day(startDays),
        endedAt: Timestamp.fromMillis(day(startDays).toMillis() + 600000),
        exchangeNumber: number, drainedVolumeMl: volume, appearance,
      });
      batch.set(doc(db, 'exchanges', 'hx-1'), { ...take('h-old', 3, 1, 101.5, 'CLEAR'), ...review('') });
      batch.set(doc(db, 'exchanges', 'hx-2'), take('h-old', 2.9, 2, 102.5, 'CLOUDY'));
      batch.set(doc(db, 'exchanges', 'hx-3'), take('h-new', 1, 1, 103.5, 'CLEAR'));
      batch.set(doc(db, 'exchanges', 'hx-foreign'), {
        ...take('foreign', 0.1, 1, 104.5, 'CLEAR'), patientUid: other.uid, patientId: 'patient002',
      });
      if (doctorOnly) {
        for (const [sourceType, sourceId, dailyRecordId, reason, age] of [
          ['DAILY_RECORD', 'h-new', 'h-new', 'Revisar medición', 0.3],
          ['EXCHANGE', 'hx-2', 'h-old', 'Revisar segunda toma', 0.2],
          ['DAILY_RECORD', 'foreign', 'foreign', 'Derivación externa', 0],
        ]) {
          const external = sourceId === 'foreign';
          batch.set(doc(db, 'incidents', sourceType + '_' + sourceId), {
            patientId: external ? 'patient002' : 'patient001', sourceType, sourceId, dailyRecordId,
            createdBy: external ? 'demo-other-nurse' : nurse.uid, createdAt: day(age), reason, status: 'OPEN',
          });
        }
      }
    }
    await batch.commit();
  });

  // Detectar cualquier cambio ajeno a la resolución esperada.
  async function snapshot() {
    // withSecurityRulesDisabled espera al callback, pero no devuelve su resultado.
    const all = {};
    await env.withSecurityRulesDisabled(async context => {
      const db = context.firestore();
      for (const path of ['dailyRecords', 'exchanges', 'incidents']) {
        for (const item of (await getDocsFromServer(collection(db, path))).docs) {
          all[item.ref.path] = item.data();
        }
      }
    });
    return all;
  }
  const before = historyOnly || doctorOnly || prescriptionOnly ? await snapshot() : null;
  if (doctorOnly) {
    const auth = getAuth(doctorApp);
    connectAuthEmulator(auth, 'http://127.0.0.1:9099', { disableWarnings: true });
    const db = getFirestore(doctorApp);
    connectFirestoreEmulator(db, '127.0.0.1', 8080);
    await signInWithEmailAndPassword(auth, doctor.email, password);
    assert.equal(auth.currentUser.uid, doctor.uid);
    const profile = await getDocFromServer(doc(db, 'users', doctor.uid));
    assert.equal(profile.get('role'), 'NEPHROLOGIST');
    assert.equal(profile.get('active'), true);
    const assigned = await getDocsFromServer(query(collection(db, 'patients'),
      where('nephrologistId', '==', doctor.uid), where('accountActivated', '==', true)));
    assert.deepEqual(assigned.docs.map(d => d.id).sort(), ['DL-003', 'patient001']);
    const referrals = await getDocsFromServer(query(collection(db, 'incidents'), where('patientId', '==', 'patient001')));
    assert.deepEqual(referrals.docs.map(d => d.id).sort(), ['DAILY_RECORD_h-new', 'EXCHANGE_hx-2']);
    for (const incident of referrals.docs) {
      const { sourceId, sourceType, dailyRecordId } = incident.data();
      const record = await getDocFromServer(doc(db, 'dailyRecords', dailyRecordId));
      assert.equal(record.get('patientId'), 'patient001');
      if (sourceType === 'EXCHANGE') {
        const take = await getDocFromServer(doc(db, 'exchanges', sourceId));
        assert.equal(take.get('dailyRecordId'), dailyRecordId);
        assert.equal(take.get('patientUid'), record.get('patientUid'));
        assert.equal(record.get('status'), 'VALIDATED');
      } else {
        assert.equal(record.id, sourceId);
        assert.equal(record.get('status'), 'PENDING');
      }
    }
    for (const path of ['patients/patient002', 'dailyRecords/foreign', 'exchanges/hx-foreign', 'incidents/DAILY_RECORD_foreign']) {
      await assertFails(getDocFromServer(doc(db, path)));
    }
    if (firebaseOnly) {
      const target = doc(db, 'incidents/EXCHANGE_hx-2');
      const resolveTake = () => runTransaction(db, async transaction => {
        const current = await transaction.get(target);
        if (current.get('status') === 'RESOLVED') return false;
        assert.equal(current.get('status'), 'OPEN');
        transaction.update(target, { status: 'RESOLVED', resolvedBy: doctor.uid, resolvedAt: serverTimestamp(),
          resolutionNotes: 'Valoración ficticia de la toma.' });
        return true;
      });
      assert.equal(await resolveTake(), true);
      assert.equal(await resolveTake(), false);
    }
    await signOut(auth);
    assert.equal(auth.currentUser, null);
    await signInWithEmailAndPassword(auth, secondDoctor.email, password);
    assert.equal(auth.currentUser.uid, secondDoctor.uid);
    const external = await getDocFromServer(doc(db, 'incidents/DAILY_RECORD_foreign'));
    assert.equal(external.get('patientId'), 'patient002');
    await assertFails(getDocFromServer(doc(db, 'patients/patient001')));
    await assertFails(getDocFromServer(doc(db, 'incidents/EXCHANGE_hx-2')));
    await signOut(auth);
    console.log('Auth y Firestore locales: sesiones, asignaciones, orígenes y denegaciones comprobados.');
  }

  // Cada recorrido arranca en su propio proceso para no reutilizar una FirebaseApp eliminada.
  const journeys = firebaseOnly ? [] : appointmentOnly ? ['appointmentPersistence', 'appointmentDoctor', 'appointmentReaders']
    : activationOnly ? ['activationJourney', 'registerDoctor', 'registerNurse']
    : assistantOnly ? ['patientJourney', 'assistantJourney']
    : liquidOnly ? ['patientJourney', 'liquidJourney']
    : prescriptionOnly ? ['prescriptionJourney', 'readPrescriptionJourney', 'notificationPages',
        'notificationOffline', 'notificationLive']
    : admissionOnly ? ['admissionJourney'] : doctorOnly ? ['doctorJourney'] : historyOnly ? ['historyJourney']
    : recordsOnly ? ['recordsJourney', 'reviewJourney', 'incidentJourney'] : ['patientJourney', 'nurseJourney'];
  let originalRecords;
  for (const journey of journeys) {
    if (journey === 'appointmentDoctor') await prepareAppointmentScreens();
    if (journey === 'notificationPages') {
      // Tras probar la bandeja vacía, preparar solo la paginación en la segunda cuenta.
      await env.withSecurityRulesDisabled(async context => {
        const db = context.firestore();
        const batch = writeBatch(db);
        const now = Date.now();
        for (let i = 0; i < 21; i++) {
          const sourceId = randomUUID();
          batch.set(doc(db, 'users', other.uid, 'notifications', 'prescription_' + sourceId), {
            patientId: 'patient002', sourceId, createdAt: Timestamp.fromMillis(now - (21 - i) * 60000),
            type: i === 0 ? 'PRESCRIPTION_CREATED' : 'PRESCRIPTION_UPDATED',
            readAt: i === 0 ? null : Timestamp.fromMillis(now),
          });
        }
        await batch.commit();
      });
    }
    if (journey === 'liquidJourney' || journey === 'assistantJourney') {
      originalRecords = await snapshot();
      const old = Object.values(originalRecords).filter(item => item.exchangeNumber);
      assert.equal(old.length, 1);
      assert.equal(old[0].prescriptionVersionId, undefined);
      // Sembrar una publicación anterior a la medianoche elegida en el formulario.
      await env.withSecurityRulesDisabled(async context => {
        const db = context.firestore();
        const batch = writeBatch(db);
        const first = {
          versionId: assistantOnly ? randomUUID() : 'five', previousVersionId: null, createdBy: doctor.uid,
          effectiveAt: Timestamp.fromMillis(Date.now() - 172800000), exchangesPerDay: 5,
          infusionVolumeMl: 1500, solutionType: 'Solución de prueba', dwellHours: 2,
        };
        for (const path of ['prescriptions/current', 'prescriptionVersions/' + first.versionId]) {
          batch.set(doc(db, 'patients/patient001/' + path), first);
        }
        if (assistantOnly) batch.set(doc(db, 'users', patient.uid, 'notifications', 'prescription_' + first.versionId), {
          type: 'PRESCRIPTION_CREATED', patientId: 'patient001', sourceId: first.versionId,
          createdAt: first.effectiveAt, readAt: null
        });
        await batch.commit();
      });
    }
    console.log(`Ejecutando ${journey} en demo-dialink`);
    if (prescriptionOnly || appointmentOnly) adb('shell', 'am', 'force-stop', 'com.example.dialinkapp');
    const args = ['shell', 'am', 'instrument', '-w', '-e', 'class',
      `com.example.dialinkapp.AndroidPersistenceTest#${journey}`, '-e', 'email', patient.email,
      ...(assistantOnly ? ['-e', 'assistant', '1'] : []),
      '-e', 'nurseEmail', nurse.email, '-e', 'doctorEmail', doctor.email, '-e', 'otherUid', other.uid,
      ...(doctorOnly ? ['-e', 'secondDoctorEmail', secondDoctor.email] : []),
      '-e', 'teamEmail', teamNurse.email, '-e', 'emptyEmail', emptyNurse.email,
      '-e', 'inactiveEmail', inactiveNurse.email, '-e', 'otherEmail', other.email];
    const result = activationOnly ? await runActivation(journey, args) : adb(...args, '-e', 'password', password,
      'com.example.dialinkapp.test/androidx.test.runner.AndroidJUnitRunner');
    if (assistantOnly) {
      console.log('TalkBack:', adb('shell', 'pm', 'list', 'packages', 'talkback').trim() || 'ausente');
      if (journey === 'assistantJourney' && adb('shell', 'ls', '/sdcard/Android/data/com.example.dialinkapp/files').includes('assistant')) {
        adb('pull', '/sdcard/Android/data/com.example.dialinkapp/files/assistant', resolve('.cache'));
      }
    }
    if (appointmentOnly && journey !== 'appointmentPersistence' &&
        adb('shell', 'ls', '/sdcard/Android/data/com.example.dialinkapp/files').includes('appointments197')) {
      adb('pull', '/sdcard/Android/data/com.example.dialinkapp/files/appointments197', resolve('.cache'));
    }
    if (assistantOnly || admissionOnly || activationOnly || prescriptionOnly || liquidOnly || appointmentOnly) {
      // Evitar volcados del árbol de Compose con campos o códigos.
      console.log(result.split('\n').filter(line => /AndroidPersistenceTest\.kt:\d+|OK \(1 test\)/.test(line)).join('\n'));
    } else console.log(result.replaceAll(password, '[oculto]').replace(/[\w-]+@example\.invalid/g, '[ficticio]'));
    if (result.includes('Process crashed')) {
      // Mostrar solo tipos de excepción y ubicaciones de código, sin mensajes ni datos del usuario.
      const crash = adb('logcat', '-b', 'crash', '-d', '-v', 'raw', 'AndroidRuntime:E', '*:S');
      for (const line of crash.split(/\r?\n/)) {
        const location = line.trim().match(/^(?:Caused by: )?[\w.$]+(?:Exception|Error)\b|^at [\w.$]+\([\w.: ]+\)/);
        if (location) console.log(location[0]);
      }
    }
    if ((assistantOnly || prescriptionOnly || appointmentOnly) && !result.includes('OK (1 test)')) {
      const diagnostic = result.match(/[\w.]+(?:Exception|Error)|Process crashed|Process died|INSTRUMENTATION_\w+|Tests run: \d+|Time: [\d.]+/g);
      console.log('Instrumentación', result.length, diagnostic?.slice(0, 10));
    }
    if (journey === 'notificationLive') {
      adb('pull', '/sdcard/Android/data/com.example.dialinkapp/files/notifications', resolve('.cache'));
      adb('pull', '/sdcard/Android/data/com.example.dialinkapp/files/prescription', resolve('.cache'));
      for (const name of ['14-avisos', '15-pauta-posterior', '16-leido']) {
        copyFileSync(`.cache/prescription/${name}-200.png`, `.cache/notifications/${name}-200.png`);
      }
      if (result.includes('OK (1 test)')) console.log(readFileSync('.cache/notifications/accesibilidad.txt', 'utf8'));
      const failures = [];
      for (const name of ['AppNavigationTest', 'PatientAccessibilityTest']) {
        adb('shell', 'am', 'force-stop', 'com.example.dialinkapp');
        const report = adb('shell', 'am', 'instrument', '-w', '-e', 'class', 'com.example.dialinkapp.' + name,
          'com.example.dialinkapp.test/androidx.test.runner.AndroidJUnitRunner');
        console.log(name, report.split('\n').filter(line => /Test\.kt:\d+|OK \(/.test(line)).join('\n'));
        if (!report.includes('OK (3 tests)')) failures.push(name);
      }
      assert.deepEqual(failures, []);
    }
    assert.ok(result.includes('OK (1 test)'), 'Falló la prueba instrumentada');
    if (activationOnly && journey.startsWith('register')) {
      adb('pull', '/sdcard/Android/data/com.example.dialinkapp/files/professional', resolve('.cache'));
    }
  }
  async function concurrentRead(latestNotice) {
    // Dos clientes independientes del titular intentan confirmar el mismo aviso.
    const mark = db => runTransaction(db, async tx => {
      const ref = doc(db, latestNotice);
      if ((await tx.get(ref)).get('readAt') !== null) return false;
      tx.update(ref, { readAt: serverTimestamp() });
      return true;
    });
    const clients = [0, 1].map(() => env.authenticatedContext(patient.uid).firestore());
    const marked = await Promise.allSettled(clients.map(mark));
    const winner = marked.findIndex(r => r.status === 'fulfilled' && r.value);
    assert.notEqual(winner, -1);
    // El segundo cliente puede leer la fecha ya guardada o recibir la denegación de sobrescritura.
    const otherResult = marked[1 - winner];
    if (otherResult.status === 'rejected') assert.equal(otherResult.reason.code, 'permission-denied');
    else assert.equal(otherResult.value, false);
    const readAt = (await getDocFromServer(doc(clients[0], latestNotice))).get('readAt');
    assert.ok(readAt instanceof Timestamp);
    assert.equal(await mark(clients[1 - winner]), false);
    assert.deepEqual((await getDocFromServer(doc(clients[1], latestNotice))).get('readAt'), readAt);
    console.log('Marcado concurrente y primera fecha conservada.');
  }

  async function prepareAppointmentScreens() {
    await env.withSecurityRulesDisabled(async context => {
      const db = context.firestore();
      const visits = await getDocsFromServer(collection(db, 'patients/patient001/appointments'));
      assert.equal(visits.size, 2);
      const notices = await getDocsFromServer(collection(db, 'users', patient.uid, 'notifications'));
      assert.equal(notices.size, 5);
      assert.deepEqual(notices.docs.filter(d => !d.get('fixture')).map(d => d.get('type')).sort(),
        ['APPOINTMENT_CANCELLED', 'APPOINTMENT_CREATED', 'APPOINTMENT_UPDATED', 'PRESCRIPTION_CREATED']);
      const cancelled = visits.docs.find(d => d.get('status') === 'CANCELLED');
      const key = 'appointment_' + cancelled.id + '_' + cancelled.get('revisionId');
      assert.deepEqual(notices.docs.find(d => d.id === key).data(), {
        type: 'APPOINTMENT_CANCELLED', patientId: 'patient001', sourceId: cancelled.id,
        createdAt: cancelled.get('updatedAt'), readAt: null,
      });
      // concurrentRead crea dos clientes del paciente sujetos a las reglas.
      await concurrentRead(notices.docs.find(d => d.id === key).ref.path);
      // Separar los dos escenarios. La clave malformada de persistencia invalidaría la bandeja.
      const batch = writeBatch(db);
      for (const visit of visits.docs) batch.delete(visit.ref);
      for (const notice of notices.docs) if (notice.get('type') !== 'PRESCRIPTION_CREATED') batch.delete(notice.ref);
      const now = Timestamp.now();
      for (const [days, reason, location] of [[-1, 'Visita anterior', 'Sala 1'], [7, 'Seguimiento', 'Sala 2']]) {
        const date = new Date();
        date.setUTCHours(12, 15, 0, 0);
        date.setUTCDate(date.getUTCDate() + days);
        batch.set(doc(db, 'patients/patient001/appointments', randomUUID()), {
          scheduledAt: Timestamp.fromDate(date), reason, location, notes: 'Ejemplo de prueba',
          status: 'SCHEDULED', createdBy: doctor.uid, createdAt: now,
          updatedBy: doctor.uid, updatedAt: now, revisionId: randomUUID(),
        });
      }
      // Segunda cuenta sin citas, con un aviso cuyo origen no existe.
      const sourceId = randomUUID();
      batch.set(doc(db, 'users', other.uid, 'notifications', 'appointment_' + sourceId + '_' + randomUUID()), {
        type: 'APPOINTMENT_CREATED', patientId: 'patient002', sourceId, createdAt: now, readAt: null,
      });
      await batch.commit();
    });
    console.log('Citas y avisos verificados en Firestore local.');
  }
  if (appointmentOnly) {
    await env.withSecurityRulesDisabled(async context => {
      const db = context.firestore();
      const visits = await getDocsFromServer(collection(db, 'patients/patient001/appointments'));
      assert.deepEqual(visits.docs.map(d => d.get('status')).sort(), ['CANCELLED', 'COMPLETED', 'SCHEDULED']);
      const cancelled = visits.docs.find(d => d.get('status') === 'CANCELLED');
      assert.equal(cancelled.get('reason'), 'Revisión modificada');
      const notices = await getDocsFromServer(collection(db, 'users', patient.uid, 'notifications'));
      assert.equal(notices.size, 4);
      for (const type of ['CREATED', 'UPDATED', 'CANCELLED']) {
        const notice = notices.docs.find(d => d.get('type') === 'APPOINTMENT_' + type);
        assert.equal(notice.get('sourceId'), cancelled.id);
        assert.ok(notice.get('readAt') instanceof Timestamp);
      }
      assert.equal(notices.docs.find(d => d.get('type') === 'PRESCRIPTION_CREATED').get('readAt'), null);
      const missing = await getDocsFromServer(collection(db, 'users', other.uid, 'notifications'));
      assert.equal(missing.size, 1);
      assert.equal(missing.docs[0].get('readAt'), null);
    });
    console.log('Tres perfiles y marcado individual comprobados. Capturas en .cache/appointments197.');
    console.log('Paquete TalkBack instalado:', adb('shell', 'pm', 'list', 'packages', 'talkback').includes('talkback'));
  } else if (doctorOnly) {
    const auth = getAuth(doctorApp);
    const db = getFirestore(doctorApp);
    await signInWithEmailAndPassword(auth, nurse.email, password);
    const path = 'incidents/EXCHANGE_hx-2';
    const saved = (await getDocFromServer(doc(db, path))).data();
    assert.ok(saved.resolvedAt instanceof Timestamp);
    const expected = { ...before[path], status: 'RESOLVED', resolvedBy: doctor.uid, resolvedAt: saved.resolvedAt,
      resolutionNotes: 'Valoración ficticia de la toma.' };
    assert.deepEqual(saved, expected);
    await assertFails(updateDoc(doc(db, 'incidents/DAILY_RECORD_h-new'), {
      status: 'RESOLVED', resolvedBy: nurse.uid, resolvedAt: serverTimestamp(), resolutionNotes: 'Intento no autorizado',
    }));
    await signOut(auth);
    assert.deepEqual(await snapshot(), { ...before, [path]: expected });
    console.log('Resolución persistida y visible para enfermería, sin cambios clínicos ni de revisión.');
    if (!firebaseOnly) {
      adb('pull', '/sdcard/Android/data/com.example.dialinkapp/files/doctor', resolve('.cache'));
      const panel = adb('shell', 'am', 'instrument', '-w', '-e', 'class', 'com.example.dialinkapp.DoctorPanelTest',
        'com.example.dialinkapp.test/androidx.test.runner.AndroidJUnitRunner');
      console.log(panel);
      assert.match(panel, /OK \(2 tests\)/);
    }
  } else if (assistantOnly) {
    assert.deepEqual(await snapshot(), originalRecords);
    console.log('Registros conservados. Capturas en .cache/assistant.');
  } else if (liquidOnly) {
    adb('pull', '/sdcard/Android/data/com.example.dialinkapp/files/liquid', resolve('.cache'));
    const after = await snapshot();
    for (const [path, original] of Object.entries(originalRecords)) {
      assert.deepEqual(after[path], original);
      delete after[path];
    }
    assert.equal(Object.keys(after).length, 2);
    const takes = Object.values(after).sort((a, b) => a.exchangeNumber - b.exchangeNumber);
    assert.deepEqual(takes.map(t => [t.exchangeNumber, t.prescriptionVersionId, t.drainedVolumeMl]),
      [[5, 'five', 321.5], [7, undefined, 456]]);
    for (const take of takes) {
      assert.equal(take.patientUid, patient.uid);
      assert.equal(take.patientId, 'patient001');
      assert.equal(take.dailyRecordId, Object.values(originalRecords).find(t => t.exchangeNumber).dailyRecordId);
      assert.equal(take.appearance, 'CLOUDY');
      assert.ok(take.endedAt.isEqual(take.startedAt));
    }
    console.log('Tomas con y sin versión e historial previo verificados. Capturas en .cache/liquid.');
    for (const [name, count] of [['PatientFormsTest', 4], ['PatientAccessibilityTest', 3]]) {
      const report = adb('shell', 'am', 'instrument', '-w', '-e', 'class', 'com.example.dialinkapp.' + name,
        'com.example.dialinkapp.test/androidx.test.runner.AndroidJUnitRunner');
      console.log(name, report.split('\n').filter(line => /Test\.kt:\d+|OK \(/.test(line)).join('\n'));
      assert.ok(report.includes('OK (' + count + ' tests)'), 'Fallo en ' + name);
    }
  } else if (prescriptionOnly) {
    let latestNotice;
    await env.withSecurityRulesDisabled(async context => {
      const db = context.firestore();
      const path = 'patients/patient001/';
      const last = (await getDocFromServer(doc(db, path + 'prescriptions/current'))).data();
      latestNotice = 'users/' + patient.uid + '/notifications/prescription_' + last.versionId;
      const versions = await getDocsFromServer(collection(db, path + 'prescriptionVersions'));
      assert.equal(versions.size, 6);
      const byId = new Map(versions.docs.map(item => [item.id, item.data()]));
      assert.deepEqual(byId.get(last.versionId), last);
      const notices = await getDocsFromServer(collection(db, 'users', patient.uid, 'notifications'));
      assert.equal(notices.size, versions.size);
      const byVersion = new Map(notices.docs.map(item => [item.id, item.data()]));
      const history = [];
      let version = last;
      while (version) {
        assert.ok(history.length < versions.size);
        history.unshift(version);
        version = byId.get(version.previousVersionId);
      }
      assert.equal(history.length, versions.size);
      for (const [index, version] of history.entries()) {
        assert.ok(version.effectiveAt instanceof Timestamp);
        assert.equal(version.createdBy, doctor.uid);
        const notice = byVersion.get('prescription_' + version.versionId);
        assert.ok(notice);
        assert.deepEqual(notice, {
          type: index === 0 ? 'PRESCRIPTION_CREATED' : 'PRESCRIPTION_UPDATED',
          sourceId: version.versionId, patientId: 'patient001', createdAt: version.effectiveAt,
          readAt: index < 3 ? notice.readAt : null,
        });
        if (index < 3) assert.ok(notice.readAt instanceof Timestamp);
      }
      const [first, middle, current] = history;
      assert.equal(first.previousVersionId, null);
      assert.equal(first.exchangesPerDay, 5);
      assert.equal(first.infusionVolumeMl, 123.5);
      assert.equal(first.dwellHours, 1.25);
      assert.equal(first.diet, 'Texto ficticio');
      assert.equal(middle.solutionType, 'Cambio simultáneo');
      assert.equal(current.solutionType, 'Solución B');
      assert.ok(!('diet' in current));
      for (const id of ['DL-003', 'patient002']) {
        assert.ok(!(await getDocFromServer(doc(db, 'patients', id, 'prescriptions', 'current'))).exists());
        assert.ok((await getDocsFromServer(collection(db, 'patients', id, 'prescriptionVersions'))).empty);
      }
    });
    assert.deepEqual(await snapshot(), before);
    console.log('Seis versiones y seis avisos. Asignaciones y registros intactos.');
    await concurrentRead(latestNotice);
    const services = adb('shell', 'pm', 'list', 'packages', 'talkback');
    console.log('Paquete TalkBack instalado:', services.includes('talkback'));
  } else if (admissionOnly || activationOnly) {
    const folder = activationOnly ? 'activation' : 'admission';
    adb('pull', '/sdcard/Android/data/com.example.dialinkapp/files/' + folder, resolve('.cache'));
    await env.withSecurityRulesDisabled(async context => {
      const db = context.firestore();
      const patients = await getDocsFromServer(query(collection(db, 'patients'), where('email', '==', 'alta@example.invalid')));
      assert.equal(patients.size, 1);
      const patient = patients.docs[0];
      assert.equal(patient.get('nurseId'), teamNurse.uid);
      assert.equal(patient.get('nephrologistId'), doctor.uid);
      assert.equal(patient.get('accountActivated'), activationOnly);
      const activation = await getDocFromServer(doc(db, 'activations', 'patient_' + patient.id));
      assert.equal(activation.get('version'), activationOnly ? 1 : 2);
      assert.equal(activation.get('state'), activationOnly ? 'COMPLETED' : 'ISSUED');
      if (activationOnly) {
        assert.equal(patient.get('uid'), activation.get('reservedUid'));
        const profile = await getDocFromServer(doc(db, 'users', patient.get('uid')));
        assert.deepEqual(profile.data(), { active: true, role: 'PATIENT', patientId: patient.id });
      }
    });
    console.log(activationOnly ? 'Activación y vínculo verificados. Capturas en .cache/activation.'
      : 'Prealta y regeneración verificadas. Capturas sin código en .cache/admission.');
  } else if (historyOnly) {
    adb('pull', '/sdcard/Android/data/com.example.dialinkapp/files/history', resolve('.cache'));
    // El historial es de solo lectura: los registros y las incidencias no cambian.
    assert.deepEqual(await snapshot(), before);
    console.log('Historial verificado sin escrituras. Capturas locales en .cache/history.');
  } else {
    if (recordsOnly) {
      adb('pull', '/sdcard/Android/data/com.example.dialinkapp/files/review', resolve('.cache'));
      adb('pull', '/sdcard/Android/data/com.example.dialinkapp/files/incidents', resolve('.cache'));
      console.log('Derivaciones verificadas. Capturas locales en .cache/incidents.');
      console.log('Revisiones verificadas. Capturas locales en .cache/review.');
    } else {
      adb('pull', '/sdcard/Android/data/com.example.dialinkapp/files/nurse', resolve('.cache'));
      console.log('Panel, listado y ficha verificados. Capturas locales en .cache/nurse.');
    }

    await env.withSecurityRulesDisabled(async context => {
      const db = context.firestore();
      const read = async path => (await getDocsFromServer(collection(db, path))).docs;
      if (recordsOnly) {
        const daily = await read('dailyRecords');
        const takes = await read('exchanges');
        const incidents = await read('incidents');
        assert.equal(incidents.length, 2);
        for (const [type, source, dailyId, reason] of [
          ['DAILY_RECORD', 'latest', 'latest', 'Solicito valoración de las constantes registradas.'],
          ['EXCHANGE', 'take-1', 'second', 'Solicito revisar los datos de esta toma.'],
        ]) {
          const saved = incidents.find(item => item.id === type + '_' + source);
          assert.ok(saved.get('createdAt') instanceof Timestamp);
          assert.deepEqual(saved.data(), {
            patientId: 'DL-003', sourceType: type, sourceId: source, dailyRecordId: dailyId,
            createdBy: teamNurse.uid, createdAt: saved.get('createdAt'), status: 'OPEN', reason,
          });
        }
        assert.equal(daily.length, 4);
        assert.equal(takes.length, 2);
        assert.equal(daily.find(d => d.id === 'latest').get('notes'), 'Ejemplo 2');
        assert.equal(takes.find(d => d.id === 'take-1').get('status'), undefined);
        const lastTake = takes.find(d => d.id === 'take-2');
        assert.ok(lastTake.get('reviewedAt').toMillis() >= lastTake.get('endedAt').toMillis());
        for (const docs of [daily, takes]) {
          const reviewed = docs.filter(d => d.get('status') === 'VALIDATED');
          assert.equal(reviewed.length, 1);
          assert.equal(reviewed[0].get('reviewedBy'), teamNurse.uid);
          assert.ok(reviewed[0].get('reviewedAt') instanceof Timestamp);
          assert.ok(reviewed[0].get('nurseNotes').length > 0);
        }
        return;
      }
      const records = await read('dailyRecords');
      const exchanges = await read('exchanges');
      assert.equal(records.length, 2);
      assert.equal(exchanges.length, 1);
      const daily = records.find(d => d.id !== 'foreign');
      const exchange = exchanges[0];
      for (const item of [daily, exchange]) {
        assert.equal(item.get('patientUid'), patient.uid);
        assert.equal(item.get('patientId'), 'patient001');
        assert.ok(item.get('createdAt') instanceof Timestamp);
      }
      assert.equal(daily.get('status'), 'PENDING');
      assert.equal(daily.get('weightKg'), 72.5);
      assert.equal(daily.get('systolic'), 120);
      assert.equal(daily.get('diastolic'), 80);
      assert.equal(daily.get('orificeStatus'), 'GOOD');
      assert.ok(daily.get('recordedAt') instanceof Timestamp);
      assert.equal(exchange.get('dailyRecordId'), daily.id);
      assert.equal(exchange.get('exchangeNumber'), 1);
      assert.equal(exchange.get('appearance'), 'CLEAR');
      assert.equal(exchange.get('drainedVolumeMl'), 100.5);
      assert.ok(exchange.get('endedAt').toMillis() >= exchange.get('startedAt').toMillis());
      const report = {};
      for (const item of [...records, exchange]) {
        report[item.ref.path] = Object.fromEntries(Object.entries(item.data()).map(([key, value]) =>
          [key, value instanceof Timestamp ? value.toDate().toISOString() : value]));
      }
      writeFileSync('.cache/android-persistence.json', JSON.stringify(report, null, 2));
      console.log('Persistencia verificada. Un registro propio y un intercambio, sin duplicados.');
    });
  }
} finally {
  if (doctorApp) await deleteApp(doctorApp);
  await env.cleanup();
}
