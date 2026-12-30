const { readFileSync } = require('node:fs');
const { join } = require('node:path');
const { parseEnv } = require('node:util');
const { createInterface } = require('node:readline/promises');
const { initializeApp, getApp, deleteApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
const { validKeys, validEmail, emailTaken, generateCode, issuedCode } = require('./preAdmission');
const { invitationRefs, validProfessional, invitationMac } = require('./professional');

// Herramienta del hospital. No se importa desde las funciones HTTP.
async function inviteProfessional(name, surname, email, role) {
  if (getApp().options.projectId !== 'demo-dialink' ||
      process.env.GCLOUD_PROJECT !== 'demo-dialink' ||
      process.env.FIREBASE_AUTH_EMULATOR_HOST !== '127.0.0.1:9099' ||
      process.env.FIRESTORE_EMULATOR_HOST !== '127.0.0.1:8080' || !validKeys()) {
    throw new Error('Entorno local no disponible');
  }
  const data = { kind: 'PROFESSIONAL', name: name.trim(), surname: surname.trim(), role };
  email = email.trim().toLowerCase();
  if (!validProfessional(data) || !validEmail(email)) return null;
  const db = getFirestore();
  if (await emailTaken(email, db)) return null;
  const { mailRef, recordRef } = invitationRefs(db, email);
  const code = generateCode();
  const issued = await db.runTransaction(async transaction => {
    const [mail, record] = await transaction.getAll(mailRef, recordRef);
    if (mail.exists || record.exists) return null;
    const fields = issuedCode(1, invitationMac(recordRef.id, data, code));
    transaction.create(mailRef, { professionalId: recordRef.id });
    transaction.create(recordRef, { ...data, ...fields, failedAttempts: 0 });
    return fields;
  });
  if (!issued) return null;
  return { code: code.match(/.{1,4}/g).join('-'), expiresAt: issued.expiresAt.toDate() };
}

async function main() {
  if (process.argv.length !== 6 || !process.stdin.isTTY || !process.stdout.isTTY) {
    throw new Error('Se requiere una terminal interactiva y cuatro argumentos');
  }
  // Fijar el destino antes de inicializar Admin SDK. Leer solo las dos claves locales.
  delete process.env.GOOGLE_APPLICATION_CREDENTIALS;
  delete process.env.FIREBASE_CONFIG;
  process.env.GCLOUD_PROJECT = 'demo-dialink';
  process.env.FIREBASE_AUTH_EMULATOR_HOST = '127.0.0.1:9099';
  process.env.FIRESTORE_EMULATOR_HOST = '127.0.0.1:8080';
  const keys = parseEnv(readFileSync(join(__dirname, '.env.local'), 'utf8'));
  process.env.IDENTITY_KEY = keys.IDENTITY_KEY;
  process.env.CODE_KEY = keys.CODE_KEY;
  const app = initializeApp({ projectId: 'demo-dialink' });
  try {
    const result = await inviteProfessional(...process.argv.slice(2));
    if (!result) {
      process.stderr.write('Datos inválidos o correo ya reservado.\n');
      process.exitCode = 1;
      return;
    }
    process.stdout.write('Caduca el ' + result.expiresAt.toISOString() + '\n');
    const terminal = createInterface({ input: process.stdin, output: process.stdout });
    try {
      await terminal.question('Código (Intro para ocultar) ' + result.code);
    } finally {
      terminal.close();
      process.stdout.moveCursor(0, -1);
      process.stdout.clearLine(0);
    }
  } finally {
    await deleteApp(app);
  }
}

if (require.main === module) main().catch(() => {
  process.stderr.write('No se pudo confirmar la emisión. Revisa la terminal, los argumentos y el entorno local.\n');
  process.exitCode = 1;
});

module.exports = { inviteProfessional };
