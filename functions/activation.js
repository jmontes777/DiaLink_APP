const { getAuth } = require('firebase-admin/auth');
const { getFirestore, FieldValue, Timestamp } = require('firebase-admin/firestore');
const { validEmail, validKeys } = require('./preAdmission');
const { linkMac, validAssignment } = require('./redemption');

// El paciente ya no necesita volver a introducir el documento ni el código.
async function validReservations(transaction, db, file, activation) {
  const records = await transaction.get(db.collection('activations').where('patientId', '==', file.id));
  const documents = records.docs.filter(row => row.id.startsWith('dni_'));
  const emails = records.docs.filter(row => row.id.startsWith('email_'));
  if (documents.length !== 1 || emails.length !== 1) return false;
  // validAssignment comprueba la referencia exacta del correo con la clave de identidad.
  return activation.linkMac === linkMac(file, documents[0].id, activation);
}

// Evitar que una cuenta figure en dos fichas o una ficha tenga dos perfiles.
async function uniqueLink(transaction, db, uid, patientId, completed) {
  const files = await transaction.get(db.collection('patients').where('uid', '==', uid).limit(2));
  const profiles = await transaction.get(db.collection('users').where('patientId', '==', patientId).limit(2));
  if (!completed) return files.empty && profiles.empty;
  return files.size === 1 && files.docs[0].id === patientId &&
    profiles.size === 1 && profiles.docs[0].id === uid;
}

async function patientActivation(token, complete) {
  if (!validKeys()) throw new Error('Claves locales no disponibles');
  const auth = getAuth();
  const claims = await auth.verifyIdToken(token, true);
  const { uid } = claims;
  const account = await auth.getUser(uid);
  if (account.disabled || !validEmail(account.email) || account.email !== claims.email) return null;
  // El token anterior a la verificación no permite completar el alta.
  const emailVerified = account.emailVerified === true && claims.email_verified === true;
  if (complete && !emailVerified) return null;

  const db = getFirestore();
  return db.runTransaction(async transaction => {
    // Solo el UID autenticado identifica la operación. Rechazar resultados ambiguos.
    const matches = await transaction.get(db.collection('activations').where('reservedUid', '==', uid).limit(2));
    if (matches.size !== 1) return null;
    const record = matches.docs[0];
    const activation = record.data();
    const { state, patientId, operationId, version, completedAt } = activation;
    const completed = state === 'COMPLETED';
    if (state !== 'AWAITING_EMAIL' && !completed) return null;
    if (typeof patientId !== 'string' || !/^[a-zA-Z0-9_-]{1,128}$/.test(patientId) ||
        record.id !== 'patient_' + patientId || typeof operationId !== 'string' || !operationId ||
        !Number.isSafeInteger(version) || version < 1 || !(activation.consumedAt instanceof Timestamp) ||
        'codeMac' in activation || (!completed && 'completedAt' in activation)) return null;

    const file = await transaction.get(db.collection('patients').doc(patientId));
    if (file.get('email') !== account.email ||
        !await validReservations(transaction, db, file, activation) ||
        !await validAssignment(transaction, db, file, uid, completed) ||
        !await uniqueLink(transaction, db, uid, patientId, completed)) return null;

    if (completed) {
      // Reintento tras perder la respuesta. Nunca reparar ni reactivar perfiles.
      if (!emailVerified || !(completedAt instanceof Timestamp) ||
          !completedAt.isEqual(file.get('activatedAt'))) return null;
      return { state, emailVerified };
    }
    if (!complete) return { state, emailVerified };

    const now = FieldValue.serverTimestamp();
    transaction.create(db.collection('users').doc(uid), { role: 'PATIENT', active: true, patientId });
    transaction.update(file.ref, { uid, accountActivated: true, activatedAt: now });
    transaction.update(record.ref, { state: 'COMPLETED', completedAt: now });
    return { state: 'COMPLETED', emailVerified: true };
  });
}

module.exports = { patientActivation };
