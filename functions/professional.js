const { validName, mac } = require('./preAdmission');

function invitationRefs(db, email) {
  const records = db.collection('activations');
  const key = process.env.IDENTITY_KEY;
  return {
    mailRef: records.doc('email_' + mac(key, 'email', email)),
    recordRef: records.doc('professional_' + mac(key, 'professional', email)),
  };
}

function validProfessional(data) {
  return data?.kind === 'PROFESSIONAL' && !('patientId' in data) &&
    ['NEPHROLOGIST', 'NURSE'].includes(data.role) && validName(data.name) && validName(data.surname);
}

// El identificador ya depende del correo. Proteger también lo que autorizó el hospital.
function invitationMac(id, data, code) {
  return mac(process.env.CODE_KEY, 'professional', id, data.name, data.surname, data.role, 1, code);
}

function professionalLinkMac(id, data, operation) {
  return mac(process.env.IDENTITY_KEY, 'professionalLink', id, data.name, data.surname, data.role,
    operation.operationId, operation.reservedUid, data.version);
}

function ownsReservation(mail, record) {
  return mail.get('professionalId') === record.id && mail.get('patientId') === undefined;
}

// Comprobación común al confirmar Auth, consultar y finalizar. Nunca adoptar un perfil previo.
async function validProfessionalLink(transaction, db, record, email, completed = false) {
  const data = record.data();
  const { mailRef, recordRef } = invitationRefs(db, email);
  if (!validProfessional(data) || record.id !== recordRef.id || data.version !== 1 ||
      data.linkMac !== professionalLinkMac(record.id, data, data)) return false;
  const [mail, profile] = await transaction.getAll(mailRef, db.collection('users').doc(data.reservedUid));
  if (!ownsReservation(mail, record)) return false;
  const files = await transaction.get(db.collection('patients').where('uid', '==', data.reservedUid).limit(1));
  if (!files.empty) return false;
  if (!completed) return !profile.exists;
  return profile.get('active') === true && profile.get('role') === data.role &&
    profile.get('name') === data.name && profile.get('surname') === data.surname &&
    profile.get('patientId') === undefined;
}

module.exports = {
  invitationRefs, validProfessional, invitationMac, professionalLinkMac, ownsReservation, validProfessionalLink,
};
