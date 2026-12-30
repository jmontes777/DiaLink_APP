const { randomUUID, timingSafeEqual } = require('node:crypto');
const { getAuth } = require('firebase-admin/auth');
const { getFirestore, FieldValue, Timestamp } = require('firebase-admin/firestore');
const {
  normalizeDocument, validEmail, validKeys, mac, codeAlphabet, pendingStatus, hour,
} = require('./preAdmission');

const minute = 60 * 1000;

function normalizeRedemption(body) {
  if (!body || Object.keys(body).length !== 3 ||
      typeof body.documentNumber !== 'string' || typeof body.code !== 'string' ||
      typeof body.password !== 'string') return null;

  const { password } = body;
  // No recortar ni cambiar la contraseña que recibirá Authentication.
  if (password.length > 256 || !password.isWellFormed() || !password.trim()) return null;
  const length = Array.from(password).length;
  if (length < 12 || length > 128) return null;
  const documentNumber = normalizeDocument(body.documentNumber);
  const code = body.code.replace(/[ -]/g, '').toUpperCase();
  if (!documentNumber || code.length !== 26 ||
      !Array.from(code).every(symbol => codeAlphabet.includes(symbol))) return null;
  return { documentNumber, code, password };
}

// Contar antes de buscar la ficha, incluso si nunca se ha emitido un código.
async function allowAttempt(db, origin, documentNumber) {
  const records = db.collection('activations');
  const key = process.env.IDENTITY_KEY;
  const originRef = records.doc('origin_' + mac(key, 'origin', origin));
  const attemptsRef = records.doc('attempts_' + mac(key, 'attempts', documentNumber));
  return db.runTransaction(async transaction => {
    const [source, document] = await transaction.getAll(originRef, attemptsRef);
    const now = Timestamp.now();
    const recent = (snapshot, interval) => (snapshot.get('attempts') || [])
      .filter(time => time.toMillis() > now.toMillis() - interval);
    const byOrigin = recent(source, minute);
    if (byOrigin.length >= 60) return false;
    transaction.set(originRef, { attempts: [...byOrigin, now] });
    const byDocument = recent(document, 15 * minute);
    if (byDocument.length >= 6) return false;
    transaction.set(attemptsRef, { attempts: [...byDocument, now] });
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
  if (mail.get('patientId') !== file.id ||
      doctor.get('role') !== 'NEPHROLOGIST' || doctor.get('active') !== true ||
      nurse.get('role') !== 'NURSE' || nurse.get('active') !== true) return false;
  if (!completed) return !profile.exists;
  return profile.get('active') === true && profile.get('role') === 'PATIENT' &&
    profile.get('patientId') === file.id;
}

async function reserveOperation(db, dniRef, code) {
  const operationId = randomUUID();
  const reservedUid = randomUUID();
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
    const expected = valid ? activation.codeMac : '0'.repeat(64);
    const received = mac(process.env.CODE_KEY, patientId, valid ? activation.version : 1, code);
    const matches = timingSafeEqual(Buffer.from(expected, 'hex'), Buffer.from(received, 'hex'));
    if (!valid) return null;

    const { issuedAt, expiresAt, failedAttempts, blockedUntil, version } = activation;
    if (!(issuedAt instanceof Timestamp) || issuedAt.toMillis() > now ||
        expiresAt.toMillis() - issuedAt.toMillis() !== 48 * hour ||
        !Number.isSafeInteger(failedAttempts) || failedAttempts < 0 ||
        (blockedUntil !== undefined && (!(blockedUntil instanceof Timestamp) ||
          blockedUntil.toMillis() > now))) return null;

    if (!matches) {
      // Devolver sin lanzar una excepción para que Firestore confirme el fallo.
      const failures = failedAttempts + 1;
      const changes = { failedAttempts: failures };
      if (failures >= 3) {
        const delay = Math.min(15 * minute, 30000 * 2 ** (failures - 3));
        changes.blockedUntil = Timestamp.fromMillis(now + delay);
      }
      transaction.update(recordRef, changes);
      return null;
    }

    if (!await validAssignment(transaction, db, file, reservedUid) ||
        Date.now() >= expiresAt.toMillis()) return null;
    transaction.update(recordRef, {
      state: 'LINKING', operationId, reservedUid,
      linkMac: linkMac(file, dniRef.id, { operationId, reservedUid, version }),
      consumedAt: FieldValue.serverTimestamp(), codeMac: FieldValue.delete(),
    });
    return { operationId, reservedUid, version, fileRef, recordRef, email: file.get('email') };
  });
}

async function confirmAccount(db, dniRef, operation, account) {
  const { operationId, reservedUid, version, fileRef, recordRef, email } = operation;
  if (account.uid !== reservedUid || account.email !== email || account.disabled) return false;
  return db.runTransaction(async transaction => {
    const [dni, file, record] = await transaction.getAll(dniRef, fileRef, recordRef);
    if (dni.get('patientId') !== file.id || file.get('email') !== email ||
        record.get('patientId') !== file.id || record.get('version') !== version ||
        record.get('operationId') !== operationId || record.get('reservedUid') !== reservedUid ||
        record.get('state') !== 'LINKING' || !(record.get('consumedAt') instanceof Timestamp) ||
        record.get('codeMac') !== undefined || record.get('completedAt') !== undefined ||
        record.get('linkMac') !== linkMac(file, dniRef.id, operation) ||
        !await validAssignment(transaction, db, file, reservedUid)) return false;

    transaction.update(recordRef, { state: 'AWAITING_EMAIL' });
    return true;
  });
}

async function redeemCode(body, origin) {
  if (!validKeys()) throw new Error('Claves locales no disponibles');
  const data = normalizeRedemption(body);
  if (!data) return false;
  const db = getFirestore();
  if (!await allowAttempt(db, origin, data.documentNumber)) return false;
  const dniRef = db.collection('activations').doc('dni_' + mac(process.env.IDENTITY_KEY, 'dni', data.documentNumber));
  const operation = await reserveOperation(db, dniRef, data.code);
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
  return confirmAccount(db, dniRef, operation, account);
}

module.exports = { redeemCode, linkMac, validAssignment };
