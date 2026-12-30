const { randomUUID, timingSafeEqual } = require('node:crypto');
const { getAuth } = require('firebase-admin/auth');
const { getFirestore, FieldValue, Timestamp } = require('firebase-admin/firestore');
const {
  normalizeDocument, validEmail, validKeys, mac, codeAlphabet, pendingStatus, codeStatus, hour,
} = require('./preAdmission');
const {
  invitationRefs, validProfessional, invitationMac, professionalLinkMac, ownsReservation, validProfessionalLink,
} = require('./professional');

const minute = 60 * 1000;

function normalizeRedemption(body, professional) {
  const field = professional ? 'email' : 'documentNumber';
  if (!body || Object.keys(body).length !== 3 ||
      typeof body[field] !== 'string' || typeof body.code !== 'string' ||
      typeof body.password !== 'string') return null;

  const { password } = body;
  // No recortar ni cambiar la contraseña que recibirá Authentication.
  if (password.length > 256 || !password.isWellFormed() || !password.trim()) return null;
  const length = Array.from(password).length;
  if (length < 12 || length > 128) return null;
  const identity = professional ? body.email.trim().toLowerCase() : normalizeDocument(body.documentNumber);
  if (!identity || (professional && !validEmail(identity))) return null;
  const code = body.code.replace(/[ -]/g, '').toUpperCase();
  if (code.length !== 26 ||
      !Array.from(code).every(symbol => codeAlphabet.includes(symbol))) return null;
  return { identity, code, password };
}

// Contar antes de buscar la identidad, incluso si nunca se ha emitido un código.
async function allowAttempt(db, origin, identity) {
  const records = db.collection('activations');
  const key = process.env.IDENTITY_KEY;
  const originRef = records.doc('origin_' + mac(key, 'origin', origin));
  const attemptsRef = records.doc('attempts_' + mac(key, 'attempts', identity));
  return db.runTransaction(async transaction => {
    const [source, attempts] = await transaction.getAll(originRef, attemptsRef);
    const now = Timestamp.now();
    const recent = (snapshot, interval) => (snapshot.get('attempts') || [])
      .filter(time => time.toMillis() > now.toMillis() - interval);
    const byOrigin = recent(source, minute);
    if (byOrigin.length >= 60) return false;
    transaction.set(originRef, { attempts: [...byOrigin, now] });
    const byIdentity = recent(attempts, 15 * minute);
    if (byIdentity.length >= 6) return false;
    transaction.set(attemptsRef, { attempts: [...byIdentity, now] });
    return true;
  });
}

// Detectar sustituciones de identidad, equipo u operación entre el canje y la verificación.
function linkMac(file, dniId, operation) {
  return mac(process.env.IDENTITY_KEY, 'link', file.id, dniId, file.get('email'),
    file.get('nephrologistId'), file.get('nurseId'),
    operation.operationId, operation.reservedUid, operation.version);
}

// Solo un reintento de una activación completada puede encontrar el perfil ya creado.
async function validAssignment(transaction, db, file, reservedUid, completed = false) {
  const { email, nephrologistId, nurseId, uid, accountActivated } = file.data() || {};
  const validId = id => typeof id === 'string' && id.trim() && !id.includes('/');
  if (uid !== (completed ? reservedUid : null) || accountActivated !== completed || !validEmail(email) ||
      (!completed && file.get('activatedAt') !== undefined) ||
      !validId(nephrologistId) || !validId(nurseId)) return false;

  const users = db.collection('users');
  const emailId = 'email_' + mac(process.env.IDENTITY_KEY, 'email', email);
  const [mail, doctor, nurse, profile] = await transaction.getAll(
    db.collection('activations').doc(emailId), users.doc(nephrologistId),
    users.doc(nurseId), users.doc(reservedUid));
  if (mail.get('patientId') !== file.id || mail.get('professionalId') !== undefined ||
      doctor.get('role') !== 'NEPHROLOGIST' || doctor.get('active') !== true ||
      nurse.get('role') !== 'NURSE' || nurse.get('active') !== true) return false;
  if (!completed) return !profile.exists;
  return profile.get('active') === true && profile.get('role') === 'PATIENT' &&
    profile.get('patientId') === file.id;
}

function checkCode(transaction, record, valid, received, now) {
  const expected = valid ? record.get('codeMac') : '0'.repeat(64);
  const matches = timingSafeEqual(Buffer.from(expected, 'hex'), Buffer.from(received, 'hex'));
  if (!valid) return false;
  const { issuedAt, expiresAt, failedAttempts, blockedUntil } = record.data();
  if (!(issuedAt instanceof Timestamp) || issuedAt.toMillis() > now ||
      expiresAt.toMillis() - issuedAt.toMillis() !== 48 * hour ||
      !Number.isSafeInteger(failedAttempts) || failedAttempts < 0 ||
      (blockedUntil !== undefined && (!(blockedUntil instanceof Timestamp) ||
        blockedUntil.toMillis() > now))) return false;
  if (matches) return true;

  // Devolver sin lanzar una excepción para que Firestore confirme el fallo.
  const failures = failedAttempts + 1;
  const changes = { failedAttempts: failures };
  if (failures >= 3) {
    const delay = Math.min(15 * minute, 30000 * 2 ** (failures - 3));
    changes.blockedUntil = Timestamp.fromMillis(now + delay);
  }
  transaction.update(record.ref, changes);
  return false;
}

function consumeCode(transaction, record, operation, linkMac) {
  if (Date.now() >= record.get('expiresAt').toMillis()) return null;
  transaction.update(record.ref, {
    state: 'LINKING', ...operation, linkMac,
    consumedAt: FieldValue.serverTimestamp(), codeMac: FieldValue.delete(),
  });
  return { ...operation, version: record.get('version'), recordRef: record.ref, linkMac };
}

async function reserveInvitation(db, email, code, operation) {
  const { mailRef, recordRef } = invitationRefs(db, email);
  return db.runTransaction(async transaction => {
    const [mail, record] = await transaction.getAll(mailRef, recordRef);
    const data = record.data() || {};
    const now = Date.now();
    const valid = ownsReservation(mail, record) && validProfessional(data) &&
      data.version === 1 && codeStatus(data, now) === 'VALID';
    const received = invitationMac(record.id, data, code);
    if (!checkCode(transaction, record, valid, received, now)) return null;
    const profile = await transaction.get(db.collection('users').doc(operation.reservedUid));
    if (profile.exists) return null;
    const reserved = consumeCode(transaction, record, operation, professionalLinkMac(record.id, data, operation));
    return reserved && { ...reserved, email };
  });
}

async function reservePatient(db, documentNumber, code, operation) {
  const dniRef = db.collection('activations').doc('dni_' + mac(process.env.IDENTITY_KEY, 'dni', documentNumber));
  return db.runTransaction(async transaction => {
    const dni = await transaction.get(dniRef);
    // Mantener las dos lecturas y la comparación también si falta la reserva.
    const id = dni.get('patientId');
    const hasReservation = typeof id === 'string' && /^[a-zA-Z0-9_-]{1,128}$/.test(id);
    const patientId = hasReservation ? id : 'missing';
    const fileRef = db.collection('patients').doc(patientId);
    const recordRef = db.collection('activations').doc('patient_' + patientId);
    const [file, record] = await transaction.getAll(fileRef, recordRef);
    const activation = record.data();
    const now = Date.now();
    const valid = hasReservation && pendingStatus(file, activation, now) === 'VALID';
    const received = mac(process.env.CODE_KEY, patientId, valid ? activation.version : 1, code);
    if (!checkCode(transaction, record, valid, received, now) ||
        !await validAssignment(transaction, db, file, operation.reservedUid)) return null;
    const proof = linkMac(file, dniRef.id, { ...operation, version: activation.version });
    const reserved = consumeCode(transaction, record, operation, proof);
    return reserved && { ...reserved, dniRef, fileRef, email: file.get('email') };
  });
}

async function confirmAccount(db, operation, account) {
  const { operationId, reservedUid, version, dniRef, fileRef, recordRef, email } = operation;
  if (account.uid !== reservedUid || account.email !== email || account.disabled) return false;
  return db.runTransaction(async transaction => {
    const record = await transaction.get(recordRef);
    if (record.get('version') !== version || record.get('linkMac') !== operation.linkMac ||
        record.get('operationId') !== operationId || record.get('reservedUid') !== reservedUid ||
        record.get('state') !== 'LINKING' || !(record.get('consumedAt') instanceof Timestamp) ||
        record.get('codeMac') !== undefined || record.get('completedAt') !== undefined) return false;
    if (fileRef) {
      const [dni, file] = await transaction.getAll(dniRef, fileRef);
      if (dni.get('patientId') !== file.id || file.get('email') !== email ||
          record.get('patientId') !== file.id || record.get('kind') !== undefined ||
          record.get('linkMac') !== linkMac(file, dniRef.id, operation) ||
          !await validAssignment(transaction, db, file, reservedUid)) return false;
    } else if (!await validProfessionalLink(transaction, db, record, email)) return false;

    transaction.update(recordRef, { state: 'AWAITING_EMAIL' });
    return true;
  });
}

async function redeemCode(body, origin, professional = false) {
  if (!validKeys()) throw new Error('Claves locales no disponibles');
  const data = normalizeRedemption(body, professional);
  if (!data) return false;
  const db = getFirestore();
  if (!await allowAttempt(db, origin, data.identity)) return false;
  const ids = { operationId: randomUUID(), reservedUid: randomUUID() };
  const reserve = professional ? reserveInvitation : reservePatient;
  const operation = await reserve(db, data.identity, data.code, ids);
  if (!operation) return false;

  // Solo el ganador llega aquí. Firestore puede repetir una transacción, nunca esta llamada.
  let account;
  try {
    account = await getAuth().createUser({
      uid: operation.reservedUid, email: operation.email, password: data.password, emailVerified: false,
    });
  } catch (error) {
    // Mantener LINKING para revisión. Nunca reutilizar una cuenta por su correo.
    if (['auth/email-already-exists', 'auth/uid-already-exists'].includes(error.code)) return false;
    throw error;
  }
  return confirmAccount(db, operation, account);
}

module.exports = { redeemCode, linkMac, validAssignment };
