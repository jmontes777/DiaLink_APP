const { onRequest } = require('firebase-functions/v2/https');
const { initializeApp, getApps } = require('firebase-admin/app');
const { getAuth } = require('firebase-admin/auth');
const { getFirestore } = require('firebase-admin/firestore');
const { createPreAdmission, listNurses, listPendingPatients, regenerateCode } = require('./preAdmission');

// Comprobar el entorno antes de abrir cualquier conexión de Admin SDK.
function isLocalBackend() {
  return process.env.FUNCTIONS_EMULATOR === 'true'
    && process.env.GCLOUD_PROJECT === 'demo-dialink'
    && process.env.FIREBASE_AUTH_EMULATOR_HOST === '127.0.0.1:9099'
    && process.env.FIRESTORE_EMULATOR_HOST === '127.0.0.1:8080';
}

async function professionalRequest(request, response, operation) {
  response.set('Cache-Control', 'no-store');
  if (!isLocalBackend()) return response.sendStatus(503);
  if (request.method !== 'POST') return response.set('Allow', 'POST').sendStatus(405);

  const token = request.get('Authorization')?.match(/^Bearer (\S+)$/i)?.[1];
  if (!token) return response.sendStatus(401);

  try {
    if (getApps().length === 0) initializeApp({ projectId: 'demo-dialink' });
    // Comprobar también si la cuenta está deshabilitada o la sesión revocada.
    const { uid } = await getAuth().verifyIdToken(token, true);
    const profile = await getFirestore().collection('users').doc(uid).get();
    const role = profile.get('role');
    if (profile.get('active') !== true || !['NEPHROLOGIST', 'NURSE'].includes(role)) {
      return response.sendStatus(403);
    }
    if (!operation) return response.json({ role });
    if (role !== 'NEPHROLOGIST') return response.sendStatus(403);
    return await operation(uid, request.body, response);
  } catch (error) {
    // No exponer detalles del token, del perfil ni del error interno.
    const denied = ['auth/argument-error', 'auth/invalid-id-token', 'auth/id-token-expired',
      'auth/id-token-revoked', 'auth/user-disabled', 'auth/user-not-found'];
    return response.sendStatus(denied.includes(error.code) ? 401 : 503);
  }
}

exports.checkProfessionalSession = onRequest((req, res) => professionalRequest(req, res));
exports.listNurses = onRequest((req, res) => professionalRequest(req, res, listNurses));
exports.createPreAdmission = onRequest((req, res) => professionalRequest(req, res, createPreAdmission));
exports.listPendingPatients = onRequest((req, res) => professionalRequest(req, res, listPendingPatients));
exports.regenerateCode = onRequest((req, res) => professionalRequest(req, res, regenerateCode));
