import { createServer } from 'node:http';
import { connect } from 'node:net';

// Functions solo se habilita durante el recorrido de prealta o activación.
const proxy = createServer({ requireHostHeader: false }, (_, response) => response.writeHead(403).end());
proxy.on('connect', (request, client, head) => {
  const match = /^(?:127\.0\.0\.1|10\.0\.2\.2):(8080|9099|5001)$/.exec(request.url);
  if (!match || (match[1] === '5001' && process.env.DIALINK_ADMISSION_ONLY !== '1' &&
      process.env.DIALINK_ACTIVATION_ONLY !== '1')) {
    client.end('HTTP/1.1 403 Forbidden\r\n\r\n');
    return;
  }
  const server = connect(Number(match[1]), '127.0.0.1', () => {
    client.write('HTTP/1.1 200 Connection established\r\n\r\n');
    if (head.length) server.write(head);
    client.pipe(server).pipe(client);
  });
  server.on('error', () => client.destroy());
  client.on('error', () => server.destroy());
  client.on('close', () => server.destroy());
});
proxy.listen(18585, '127.0.0.1', () => console.log('Proxy local listo'));
