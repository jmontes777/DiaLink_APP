import assert from 'node:assert/strict';
import { spawnSync } from 'node:child_process';
import { randomUUID } from 'node:crypto';
import { resolve } from 'node:path';
import { writeFileSync } from 'node:fs';
import { initializeTestEnvironment } from '@firebase/rules-unit-testing';
import { collection, doc, getDocsFromServer, Timestamp, writeBatch } from 'firebase/firestore';

const projectId = 'demo-dialink';
assert.equal(process.env.GCLOUD_PROJECT, projectId);
assert.equal(process.env.FIREBASE_AUTH_EMULATOR_HOST, '127.0.0.1:9099');
assert.equal(process.env.FIRESTORE_EMULATOR_HOST, '127.0.0.1:8080');
const apkDir = resolve(process.env.DIALINK_TEST_APKS);
assert.ok(apkDir.startsWith(resolve('.cache', 'integration-')));
const adb = (...args) => {
  const result = spawnSync(process.env.DIALINK_ADB, ['-s', 'emulator-5584', ...args],
    { encoding: 'utf8', timeout: 240000 });
  assert.equal(result.status, 0, 'Fallo en ADB durante la prueba local');
  return result.stdout;
};
assert.match(adb('emu', 'avd', 'name'), /^Pixel_8\s/);
assert.match(adb('install', '-r', '-t', resolve(apkDir, 'debug/app-debug.apk')), /Success/);
assert.match(adb('install', '-r', '-t', resolve(apkDir, 'androidTest/debug/app-debug-androidTest.apk')), /Success/);
// Android 17 requiere permiso de red local para el APK temporal.
adb('shell', 'pm', 'grant', 'com.example.dialinkapp', 'android.permission.ACCESS_LOCAL_NETWORK');

// Cuentas desechables. No escribir la contraseña ni los tokens en el informe.
const password = randomUUID();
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
const env = await initializeTestEnvironment({ projectId, firestore: { host: '127.0.0.1', port: 8080 } });
try {
  await env.withSecurityRulesDisabled(async context => {
    const db = context.firestore();
    const batch = writeBatch(db);
    const now = Timestamp.now();
    batch.set(doc(db, 'users', nurse.uid), { role: 'NURSE', active: true });
    batch.set(doc(db, 'users', doctor.uid), { role: 'NEPHROLOGIST', active: true });
    for (const [id, user] of [['patient001', patient], ['patient002', other]]) {
      batch.set(doc(db, 'users', user.uid), { role: 'PATIENT', active: true, patientId: id });
      batch.set(doc(db, 'patients', id), {
        ...user, name: 'Paciente', surname: 'Ficticio', phone: '000000000',
        birthDate: Timestamp.fromMillis(0),
        nurseId: user === patient ? nurse.uid : 'demo-other-nurse',
        nephrologistId: user === patient ? doctor.uid : 'demo-other-doctor',
        accountActivated: true, createdAt: now,
      });
    }
    batch.set(doc(db, 'dailyRecords', 'foreign'), {
      patientUid: other.uid, patientId: 'patient002', createdAt: now, recordedAt: now,
      weightKg: 70, systolic: 120, diastolic: 80, orificeStatus: 'GOOD', status: 'PENDING',
    });
    await batch.commit();
  });

  // El paciente guarda y los profesionales consultan desde Android con sus propias sesiones.
  const result = adb('shell', 'am', 'instrument', '-w', '-e', 'class',
    'com.example.dialinkapp.AndroidPersistenceTest', '-e', 'email', patient.email,
    '-e', 'nurseEmail', nurse.email, '-e', 'doctorEmail', doctor.email, '-e', 'otherUid', other.uid,
    '-e', 'password', password, 'com.example.dialinkapp.test/androidx.test.runner.AndroidJUnitRunner');
  console.log(result.replaceAll(password, '[oculto]').replaceAll(patient.email, '[ficticio]')
    .replaceAll(nurse.email, '[ficticio]').replaceAll(doctor.email, '[ficticio]'));
  if (result.includes('Process crashed')) {
    // Mostrar solo tipos de excepción y ubicaciones de código, sin mensajes ni datos del usuario.
    const crash = adb('logcat', '-b', 'crash', '-d', '-v', 'raw', 'AndroidRuntime:E', '*:S');
    for (const line of crash.split(/\r?\n/)) {
      const location = line.trim().match(/^(?:Caused by: )?[\w.$]+(?:Exception|Error)\b|^at [\w.$]+\([\w.: ]+\)/);
      if (location) console.log(location[0]);
    }
  }
  assert.ok(result.includes('OK (1 test)'), 'Falló la prueba instrumentada');

  await env.withSecurityRulesDisabled(async context => {
    const db = context.firestore();
    const read = async path => (await getDocsFromServer(collection(db, path))).docs;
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
} finally {
  await env.cleanup();
}
