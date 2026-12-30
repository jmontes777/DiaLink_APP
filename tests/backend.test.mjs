import assert from 'node:assert/strict';
import { randomUUID } from 'node:crypto';
import { after, before, test } from 'node:test';
import { initializeTestEnvironment } from '@firebase/rules-unit-testing';
import {
  collection, deleteDoc, doc, getDocFromServer, getDocsFromServer,
  setDoc, setLogLevel, updateDoc,
} from 'firebase/firestore';

const projectId = 'demo-dialink';
assert.equal(process.env.GCLOUD_PROJECT, projectId);
assert.equal(process.env.FIREBASE_AUTH_EMULATOR_HOST, '127.0.0.1:9099');
assert.equal(process.env.FIRESTORE_EMULATOR_HOST, '127.0.0.1:8080');
const endpoint = 'http://127.0.0.1:5001/demo-dialink/us-central1/checkProfessionalSession';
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

function checkSession(token) {
  return fetch(endpoint, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', ...(token && { Authorization: 'Bearer ' + token }) },
    // Los datos que envía el cliente no deben decidir la autorización.
    body: JSON.stringify({ role: 'NEPHROLOGIST', active: true, uid: 'other' }),
  });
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

test('activations es privada para todos los clientes', async () => {
  const roles = ['PATIENT', 'NURSE', 'NEPHROLOGIST'];
  await environment.withSecurityRulesDisabled(async context => {
    const db = context.firestore();
    for (const role of roles) {
      await setDoc(doc(db, 'users', role), { role, active: true });
    }
    await setDoc(doc(db, 'activations', 'patient_test'), { state: 'ISSUED' });
  });
  for (const role of [null, ...roles]) {
    const client = role ? environment.authenticatedContext(role) : environment.unauthenticatedContext();
    const db = client.firestore();
    if (role) assert.ok((await getDocFromServer(doc(db, 'users', role))).exists());
    const existing = doc(db, 'activations', 'patient_test');
    const denied = { code: 'permission-denied' };
    await assert.rejects(getDocFromServer(existing), denied);
    await assert.rejects(getDocsFromServer(collection(db, 'activations')), denied);
    await assert.rejects(setDoc(doc(db, 'activations', 'new'), { state: 'ISSUED' }), denied);
    await assert.rejects(updateDoc(existing, { state: 'COMPLETED' }), denied);
    await assert.rejects(deleteDoc(existing), denied);
  }
});
