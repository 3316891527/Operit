'use strict';

const { createServer } = require('node:http');

function createFixtureServer() {
  return createServer(async (request, response) => {
    function reply(status, content, type = 'text/plain; charset=utf-8') {
      response.writeHead(status, { 'Content-Type': type });
      response.end(content);
    }
    if (request.method === 'GET') {
      if (request.url === '/ok') return reply(200, 'operit2-ok');
      if (request.url === '/download') {
        return request.headers['x-operit-selftest'] === '1'
          ? reply(200, 'operit2-ok')
          : reply(400, 'header missing');
      }
      if (request.url === '/fixture.html') {
        return reply(200, '<!doctype html><title>Operit2 fixture</title><h1>Operit2 fixture</h1><a href="/linked.html">Linked page</a>', 'text/html; charset=utf-8');
      }
      if (request.url === '/linked.html') {
        return reply(200, '<!doctype html><title>Operit2 linked page</title><h1>Operit2 linked page</h1>', 'text/html; charset=utf-8');
      }
    } else if (request.method === 'POST' && ['/echo', '/upload'].includes(request.url)) {
      try {
        const chunks = [];
        let size = 0;
        for await (const chunk of request) {
          size += chunk.length;
          if (size > 8192) {
            reply(413, 'fixture body too large');
            return;
          }
          chunks.push(chunk);
        }
        const body = Buffer.concat(chunks).toString('utf8');
        const contentType = request.headers['content-type'] ?? '';
        if (request.url === '/echo') {
          return /^application\/json\b|^text\/plain\b/i.test(contentType)
            ? reply(200, body, contentType)
            : reply(415, 'unexpected Content-Type');
        }
        return /^multipart\/form-data;\s*boundary=/i.test(contentType) &&
          body.includes('name="fixture"; filename="fixture.txt"') &&
          body.includes('compat-first\ncompat-second')
          ? reply(200, 'operit2-upload')
          : reply(400, 'invalid fixture upload');
      } catch (error) {
        console.error('读取测试 HTTP 请求失败', error.message);
        return reply(400, 'fixture request failed');
      }
    }
    reply(404, 'fixture path missing');
  });
}

if (require.main === module) {
  const port = Number(process.argv[2] ?? 18762);
  if (!Number.isInteger(port) || port < 1024 || port > 65535) throw new Error('端口须为 1024 至 65535 的整数');
  createFixtureServer().listen(port, '127.0.0.1', () => console.log(`http://127.0.0.1:${port}`));
}

module.exports = { createFixtureServer };