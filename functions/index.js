const { onRequest } = require('firebase-functions/v2/https');
const { initializeApp, getApps } = require('firebase-admin/app');
const { getAuth } = require('firebase-admin/auth');
const { getFirestore } = require('firebase-admin/firestore');
const { createPreAdmission, listNurses, listPendingPatients, regenerateCode } = require('./preAdmission');
const { redeemCode } = require('./redemption');
const { accountActivation } = require('./activation');

// Comprobar el entorno antes de abrir cualquier conexión de Admin SDK.
function isLocalBackend() {
  return process.env.FUNCTIONS_EMULATOR === 'true'
    && process.env.GCLOUD_PROJECT === 'demo-dialink'
    && process.env.FIREBASE_AUTH_EMULATOR_HOST === '127.0.0.1:9099'
    && process.env.FIRESTORE_EMULATOR_HOST === '127.0.0.1:8080';
}

function prepareRequest(request, response) {
  response.set('Cache-Control', 'no-store');
  if (!isLocalBackend()) {
    response.sendStatus(503);
    return false;
  }
  if (request.method !== 'POST') {
    response.set('Allow', 'POST').sendStatus(405);
    return false;
  }
  if (getApps().length === 0) initializeApp({ projectId: 'demo-dialink' });
  return true;
}

async function professionalRequest(request, response, operation) {
  try {
    if (!prepareRequest(request, response)) return;
    const token = request.get('Authorization')?.match(/^Bearer (\S+)$/i)?.[1];
    if (!token) return response.sendStatus(401);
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

async function redemptionRequest(req, res, professional) {
  try {
    if (!prepareRequest(req, res)) return;
    // En el emulador solo confiamos en la conexión local, nunca en cabeceras del cliente.
    const origin = req.socket.remoteAddress || 'local';
    if (req.is('application/json') && !Object.keys(req.query).length &&
        await redeemCode(req.body, origin, professional)) {
      return res.json({ next: 'SIGN_IN_TO_VERIFY_EMAIL' });
    }
    return res.status(400).json({ error: 'REDEMPTION_FAILED' });
  } catch {
    // No exponer detalles de Auth, Firestore ni el cuerpo de la petición.
    return res.sendStatus(503);
  }
}

exports.redeemCode = onRequest((req, res) => redemptionRequest(req, res, false));
exports.registerProfessional = onRequest((req, res) => redemptionRequest(req, res, true));

async function activationRequest(req, res, complete) {
  try {
    if (!prepareRequest(req, res)) return;
    const token = req.get('Authorization')?.match(/^Bearer (\S+)$/i)?.[1];
    if (!token) return res.sendStatus(401);
    if (!req.is('application/json') || !req.body || typeof req.body !== 'object' ||
        Array.isArray(req.body) || Object.keys(req.body).length || Object.keys(req.query).length) {
      return res.sendStatus(400);
    }
    const result = await accountActivation(token, complete);
    if (!result) return res.sendStatus(403);
    return res.json(result);
  } catch (error) {
    const denied = ['auth/argument-error', 'auth/invalid-id-token', 'auth/id-token-expired',
      'auth/id-token-revoked', 'auth/user-disabled', 'auth/user-not-found'];
    return res.sendStatus(denied.includes(error.code) ? 401 : 503);
  }
}

exports.getActivationStatus = onRequest((req, res) => activationRequest(req, res, false));
exports.completeActivation = onRequest((req, res) => activationRequest(req, res, true));
