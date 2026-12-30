const { createHmac, randomBytes } = require('node:crypto');
const { getAuth } = require('firebase-admin/auth');
const { getFirestore, FieldValue, Timestamp } = require('firebase-admin/firestore');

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

function validDocument(value) {
  if (!/^(?:\d{8}|[XYZ]\d{7})[A-Z]$/.test(value)) return false;
  const number = value.slice(0, -1).replace(/^[XYZ]/, letter => 'XYZ'.indexOf(letter));
  return 'TRWAGMYFPDXBNJZSQVHLCKE'[Number(number) % 23] === value.at(-1);
}

function normalizeAdmission(body) {
  const fields = ['requestId', 'name', 'surname', 'documentNumber', 'birthDate', 'email', 'phone', 'nurseId'];
  if (!body || Object.keys(body).length !== fields.length ||
      fields.some(key => typeof body[key] !== 'string')) return null;

  const { requestId, birthDate, nurseId } = body;
  const name = body.name.trim();
  const surname = body.surname.trim();
  const documentNumber = body.documentNumber.replace(/[ -]/g, '').toUpperCase();
  const email = body.email.trim().toLowerCase();
  const phone = body.phone.replace(/[ -]/g, '');
  const validName = /^[\p{L}\p{M} .’'-]{1,120}$/u;
  if (![name, surname].every(value => validName.test(value) && /\p{L}/u.test(value))) return null;
  if (!/^[a-zA-Z0-9_-]{1,128}$/.test(requestId) || !validDocument(documentNumber)) return null;
  if (!nurseId.trim() || nurseId.length > 128 || /[/\x00-\x1f]|^\.{1,2}$|^__.*__$/.test(nurseId)) return null;
  if (!/^\+?[0-9]{7,15}$/.test(phone) || email.length > 254 ||
      !/^[a-z0-9_%+'-]+(?:\.[a-z0-9_%+'-]+)*@(?:[a-z0-9](?:[a-z0-9-]*[a-z0-9])?\.)+[a-z]{2,}$/.test(email)) return null;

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
  const alphabet = '0123456789ABCDEFGHJKMNPQRSTVWXYZ';
  return Array.from(randomBytes(26), byte => alphabet[byte % 32]).join('');
}

async function emailTaken(email, db) {
  try {
    await getAuth().getUserByEmail(email);
    return true;
  } catch (error) {
    if (error.code !== 'auth/user-not-found') throw error;
  }
  // Las fichas antiguas del conjunto local no siempre tienen reserva ni cuenta Auth.
  const patients = await db.collection('patients').select('email').get();
  return patients.docs.some(doc => {
    const value = doc.get('email');
    return typeof value === 'string' && value.trim().toLowerCase() === email;
  });
}

async function createPreAdmission(uid, body, response) {
  const data = normalizeAdmission(body);
  if (!data) return response.sendStatus(400);
  const { IDENTITY_KEY, CODE_KEY } = process.env;
  const validKey = key => /^[a-f0-9]{64}$/.test(key);
  if (!validKey(IDENTITY_KEY) || !validKey(CODE_KEY) || CODE_KEY === IDENTITY_KEY) {
    return response.sendStatus(503);
  }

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
    const issuedAt = Timestamp.now();
    const expiresAt = Timestamp.fromMillis(issuedAt.toMillis() + 48 * 60 * 60 * 1000);
    transaction.create(patient, {
      name, surname, email, phone, birthDate: Timestamp.fromDate(new Date(birthDate + 'T00:00:00Z')),
      nurseId, nephrologistId: uid, uid: null, accountActivated: false, createdAt: FieldValue.serverTimestamp(),
    });
    transaction.create(dniRef, { patientId });
    transaction.create(emailRef, { patientId });
    transaction.create(requestRef, { patientId, payloadMac });
    transaction.create(privateData.doc('patient_' + patientId), {
      patientId, state: 'ISSUED', version: 1, codeMac: mac(CODE_KEY, patientId, 1, code),
      issuedBy: uid, issuedAt, expiresAt, failedAttempts: 0, lastRequestId: requestRef.id,
    });
    return { status: 201, body: { patientId, version: 1, expiresAt: expiresAt.toDate().toISOString() } };
  });

  // Solo la solicitud que confirmó la creación puede recibir el código.
  if (!result.body) return response.sendStatus(result.status);
  if (result.status === 201) result.body.code = code.match(/.{1,4}/g).join('-');
  return response.status(result.status).json(result.body);
}

module.exports = { createPreAdmission, listNurses };
