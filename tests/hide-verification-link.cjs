// Auth Emulator imprime el enlace de verificación. Filtrarlo antes de la consola y del archivo de la CLI.
const { logger } = require('../node_modules/firebase-tools/lib/logger.js');
const original = logger.format;
logger.format = {
  transform(info) {
    // logBullet coloca el prefijo en message y el enlace en los argumentos de Winston.
    const parts = [info.message, ...(info[Symbol.for('splat')] || [])];
    if (parts.some(part => typeof part === 'string' && part.includes('oobCode='))) return false;
    return original.transform(info, original.options);
  },
};
