const { createHmac, randomBytes } = require('node:crypto');
const { getAuth } = require('firebase-admin/auth');
const { getFirestore, FieldValue, Timestamp } = require('firebase-admin/firestore');

const hour = 60 * 60 * 1000;
const maxRegenerationsPerHour = 3;
const requestIdPattern = /^[a-zA-Z0-9_-]{1,128}$/;
const codeAlphabet = '0123456789ABCDEFGHJKMNPQRSTVWXYZ';

async function listNurses(uid, body, response) {
  const result = await getFirestore().collection('users')
    .where('role', '==', 'NURSE').where('active', '==', true).get();
  const nurses = result.docs.map(doc => {
    const name = [doc.get('name'), doc.get('surname')]
      .filter(value => typeof value === 'string').join(' ').trim();
    return { id: doc.id, name: name || 'Enfermería sin nombre' };
  });
  nurses.sort((a, b) => a.name.localeCompare(b.name, 'es'));
  return response.json({ nurses });
}

function normalizeDocument(input) {
  const value = input.replace(/[ -]/g, '').toUpperCase();
  if (!/^(?:\d{8}|[XYZ]\d{7})[A-Z]$/.test(value)) return null;
  const number = value.slice(0, -1).replace(/^[XYZ]/, letter => 'XYZ'.indexOf(letter));
  return 'TRWAGMYFPDXBNJZSQVHLCKE'[Number(number) % 23] === value.at(-1) ? value : null;
}

function validEmail(email) {
  return typeof email === 'string' && email.length <= 254 &&
    /^[a-z0-9_%+'-]+(?:\.[a-z0-9_%+'-]+)*@(?:[a-z0-9](?:[a-z0-9-]*[a-z0-9])?\.)+[a-z]{2,}$/.test(email);
}

function validName(value) {
  return typeof value === 'string' && /^[\p{L}\p{M} .’'-]{1,120}$/u.test(value) && /\p{L}/u.test(value);
}

function normalizeAdmission(body) {
  const fields = ['requestId', 'name', 'surname', 'documentNumber', 'birthDate', 'email', 'phone', 'nurseId'];
  if (!body || Object.keys(body).length !== fields.length ||
      fields.some(key => typeof body[key] !== 'string')) return null;

  const { requestId, birthDate, nurseId } = body;
  const name = body.name.trim();
  const surname = body.surname.trim();
  const documentNumber = normalizeDocument(body.documentNumber);
  const email = body.email.trim().toLowerCase();
  const phone = body.phone.replace(/[ -]/g, '');
  if (!validName(name) || !validName(surname)) return null;
  if (!requestIdPattern.test(requestId) || !documentNumber) return null;
  if (!nurseId.trim() || nurseId.length > 128 || /[/\x00-\x1f]|^\.{1,2}$|^__.*__$/.test(nurseId)) return null;
  if (!/^\+?[0-9]{7,15}$/.test(phone) || !validEmail(email)) return null;

  // Fecha civil de Madrid. Guardamos el día elegido a medianoche UTC.
  const today = new Intl.DateTimeFormat('sv-SE', { timeZone: 'Europe/Madrid' }).format(new Date());
  const date = new Date(birthDate + 'T00:00:00Z');
  if (!/^[0-9]{4}-\d{2}-\d{2}$/.test(birthDate) || birthDate.startsWith('0000') ||
      birthDate > today || !Number.isFinite(date.getTime()) || date.toISOString().slice(0, 10) !== birthDate) return null;
  return { requestId, name, surname, documentNumber, birthDate, email, phone, nurseId };
}

function mac(key, ...values) {
  return createHmac('sha256', Buffer.from(key, 'hex')).update(JSON.stringify(values)).digest('hex');
}

function generateCode() {
  // 26 símbolos de 5 bits independientes. Evitamos letras ambiguas.
  return Array.from(randomBytes(26), byte => codeAlphabet[byte % 32]).join('');
}

function validKeys() {
  const { IDENTITY_KEY, CODE_KEY } = process.env;
  const validKey = key => /^[a-f0-9]{64}$/.test(key);
  return validKey(IDENTITY_KEY) && validKey(CODE_KEY) && CODE_KEY !== IDENTITY_KEY;
}

function issuedCode(version, codeMac) {
  const issuedAt = Timestamp.now();
  return {
    version, state: 'ISSUED', issuedAt, codeMac,
    expiresAt: Timestamp.fromMillis(issuedAt.toMillis() + 48 * hour),
  };
}

function issueCode(patientId, version, uid, requestRef, code) {
  return {
    ...issuedCode(version, mac(process.env.CODE_KEY, patientId, version, code)),
    patientId, issuedBy: uid, lastRequestId: requestRef.id,
  };
}

function sendResult(response, result, code) {
  if (result.issued) {
    // Solo tras confirmar la transacción y sin devolver campos privados.
    const { patientId, version, expiresAt } = result.issued;
    return response.status(201).json({
      patientId, version, expiresAt: expiresAt.toDate().toISOString(), code: code.match(/.{1,4}/g).join('-'),
    });
  }
  if (result.body) return response.json(result.body);
  return response.sendStatus(result.status);
}

async function emailTaken(email, db) {
  try {
    await getAuth().getUserByEmail(email);
    return true;
  } catch (error) {
    if (error.code !== 'auth/user-not-found') throw error;
  }
  // Las fichas y perfiles antiguos pueden carecer de reserva y de cuenta Auth.
  for (const collection of ['patients', 'users']) {
    const records = await db.collection(collection).select('email').get();
    if (records.docs.some(doc => {
      const value = doc.get('email');
      return typeof value === 'string' && value.trim().toLowerCase() === email;
    })) return true;
  }
  return false;
}

async function createPreAdmission(uid, body, response) {
  const data = normalizeAdmission(body);
  if (!data) return response.sendStatus(400);
  if (!validKeys()) return response.sendStatus(503);
  const { IDENTITY_KEY } = process.env;

  const db = getFirestore();
  const users = db.collection('users');
  const privateData = db.collection('activations');
  const { requestId, documentNumber, name, surname, email, phone, birthDate, nurseId } = data;
  const patient = db.collection('patients').doc();
  const dniRef = privateData.doc('dni_' + mac(IDENTITY_KEY, 'dni', documentNumber));
  const emailRef = privateData.doc('email_' + mac(IDENTITY_KEY, 'email', email));
  const requestRef = privateData.doc('request_' + mac(IDENTITY_KEY, 'request', uid, requestId));
  const payloadMac = mac(IDENTITY_KEY, 'payload', uid, data);
  const taken = await emailTaken(email, db);
  const code = generateCode();

  const result = await db.runTransaction(async transaction => {
    // Releer las asignaciones y bloquear las reservas antes de escribir.
    const [doctor, nurse, previous, dni, mail] = await transaction.getAll(
      users.doc(uid), users.doc(nurseId), requestRef, dniRef, emailRef);
    if (doctor.get('active') !== true || doctor.get('role') !== 'NEPHROLOGIST') return { status: 403 };
    if (previous.exists) {
      if (previous.get('payloadMac') !== payloadMac) return { status: 409 };
      const patientId = previous.get('patientId');
      const file = await transaction.get(db.collection('patients').doc(patientId));
      if (file.get('nephrologistId') !== uid) return { status: 403 };
      return { status: 200, body: { patientId, alreadyCreated: true } };
    }
    if (nurse.get('role') !== 'NURSE' || nurse.get('active') !== true) return { status: 400 };
    if (taken || dni.exists || mail.exists) return { status: 409 };

    const patientId = patient.id;
    const issued = issueCode(patientId, 1, uid, requestRef, code);
    transaction.create(patient, {
      name, surname, email, phone, birthDate: Timestamp.fromDate(new Date(birthDate + 'T00:00:00Z')),
      nurseId, nephrologistId: uid, uid: null, accountActivated: false, createdAt: FieldValue.serverTimestamp(),
    });
    transaction.create(dniRef, { patientId });
    transaction.create(emailRef, { patientId });
    transaction.create(requestRef, { patientId, payloadMac });
    transaction.create(privateData.doc('patient_' + patientId), { ...issued, failedAttempts: 0 });
    return { issued };
  });

  return sendResult(response, result, code);
}

function pendingStatus(file, activation, now) {
  if (file.get('accountActivated') !== false || file.get('uid') !== null ||
      !activation || 'kind' in activation || activation.patientId !== file.id ||
      !Number.isSafeInteger(activation.version) || activation.version < 1) return null;
  if (activation.state === 'LINKING' || activation.state === 'AWAITING_EMAIL') return activation.state;
  return codeStatus(activation, now);
}

// No reparar automáticamente una vinculación parcial o un estado desconocido.
function codeStatus(activation, now) {
  if (activation.state !== 'ISSUED' || !(activation.expiresAt instanceof Timestamp) ||
      typeof activation.codeMac !== 'string' || !/^[a-f0-9]{64}$/.test(activation.codeMac) || 'consumedAt' in activation ||
      'reservedUid' in activation || 'operationId' in activation || 'completedAt' in activation ||
      'linkMac' in activation) return null;
  return now >= activation.expiresAt.toMillis() ? 'EXPIRED' : 'VALID';
}

async function listPendingPatients(uid, body, response) {
  const db = getFirestore();
  const patients = await db.runTransaction(async transaction => {
    const files = await transaction.get(db.collection('patients')
      .where('nephrologistId', '==', uid).where('accountActivated', '==', false));
    if (files.empty) return [];
    const refs = files.docs.map(file => db.collection('activations').doc('patient_' + file.id));
    const records = await transaction.getAll(...refs);
    const now = Date.now();
    const rows = [];
    for (const [index, file] of files.docs.entries()) {
      const activation = records[index].data();
      const status = pendingStatus(file, activation, now);
      if (!status) continue;
      rows.push({
        patientId: file.id, name: file.get('name'), surname: file.get('surname'),
        status, version: activation.version,
        expiresAt: activation.state === 'ISSUED' ? activation.expiresAt.toDate().toISOString() : null,
      });
    }
    return rows;
  }, { readOnly: true });
  return response.json({ patients });
}

async function regenerateCode(uid, body, response) {
  const { patientId, version, requestId } = body || {};
  if (typeof patientId !== 'string' || !/^[a-zA-Z0-9_-]{1,128}$/.test(patientId) ||
      typeof requestId !== 'string' || !requestIdPattern.test(requestId) ||
      !Number.isSafeInteger(version) || version < 1 || version >= Number.MAX_SAFE_INTEGER ||
      Object.keys(body).length !== 3) return response.sendStatus(400);
  if (!validKeys()) return response.sendStatus(503);

  const db = getFirestore();
  const privateData = db.collection('activations');
  const requestRef = privateData.doc('request_' + mac(process.env.IDENTITY_KEY, 'request', uid, requestId));
  const activationRef = privateData.doc('patient_' + patientId);
  const code = generateCode();
  const result = await db.runTransaction(async transaction => {
    const [doctor, file, record, previous] = await transaction.getAll(
      db.collection('users').doc(uid), db.collection('patients').doc(patientId), activationRef, requestRef);
    if (doctor.get('active') !== true || doctor.get('role') !== 'NEPHROLOGIST' ||
        file.get('nephrologistId') !== uid) return { status: 403 };
    const activation = record.data();
    const now = Date.now();
    const status = pendingStatus(file, activation, now);
    if (status !== 'VALID' && status !== 'EXPIRED') return { status: 409 };
    if (previous.exists) {
      if (previous.get('patientId') !== patientId || previous.get('fromVersion') !== version ||
          activation.lastRequestId !== requestRef.id || activation.version !== version + 1) return { status: 409 };
      return { body: { patientId, version: activation.version, alreadyRegenerated: true } };
    }
    if (activation.version !== version) return { status: 409 };

    // Ventana móvil por ficha. Conservar los bloqueos e intentos de canje.
    const recent = (activation.regeneratedAt || []).filter(time => time.toMillis() > now - hour);
    if (recent.length >= maxRegenerationsPerHour) return { status: 429 };
    const issued = issueCode(patientId, version + 1, uid, requestRef, code);
    transaction.update(activationRef, { ...issued, regeneratedAt: [...recent, issued.issuedAt] });
    transaction.create(requestRef, { patientId, fromVersion: version });
    return { issued };
  });
  return sendResult(response, result, code);
}

module.exports = {
  createPreAdmission, listNurses, listPendingPatients, regenerateCode,
  normalizeDocument, validEmail, validKeys, mac, codeAlphabet, pendingStatus, hour,
  validName, emailTaken, generateCode, issuedCode, codeStatus,
};
