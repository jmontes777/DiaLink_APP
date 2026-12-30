const { randomBytes } = require('node:crypto');
const { writeFileSync } = require('node:fs');
const { join } = require('node:path');

// Claves independientes para los futuros índices y verificadores. No sobrescribirlas.
const secrets = ['IDENTITY_KEY', 'CODE_KEY'].map(name =>
  name + '=' + randomBytes(32).toString('hex')
);
writeFileSync(join(__dirname, '.env.local'), secrets.join('\n') + '\n', {
  flag: 'wx', mode: 0o600,
});
