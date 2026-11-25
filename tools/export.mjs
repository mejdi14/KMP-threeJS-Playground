#!/usr/bin/env node
import { spawn } from 'node:child_process';
import { once } from 'node:events';
import { createReadStream } from 'node:fs';
import { mkdir, mkdtemp, readFile, rename, rm, stat, writeFile } from 'node:fs/promises';
import { createServer } from 'node:http';
import { tmpdir } from 'node:os';
import { extname, join, resolve, sep } from 'node:path';
import { setTimeout as delay } from 'node:timers/promises';
import { parseArgs } from 'node:util';
import { fileURLToPath } from 'node:url';

const project = fileURLToPath(new URL('../', import.meta.url));
const movie = 'the-wind-at-the-bus-stop.mp4';
const stills = new Map([
  [24, '01-establishing.png'],
  [103, '02-approach.png'],
  [159, '03-jump.png'],
  [215, '04-glance.png'],
  [286, '05-settled.png'],
]);
const contentTypes = {
  '.css': 'text/css', '.html': 'text/html', '.js': 'text/javascript',
  '.json': 'application/json', '.map': 'application/json', '.mjs': 'text/javascript',
  '.wasm': 'application/wasm',
};

function launch(executable, args, stdio) {
  const child = spawn(executable, args, { stdio });
  let diagnostics = '';
  child.stderr.on('data', chunk => {
    diagnostics = (diagnostics + chunk).slice(-4000);
  });
  child.stdin?.on('error', () => {});
  const finished = new Promise(resolveResult => {
    child.once('error', error => resolveResult({ error }));
    child.once('close', (code, signal) => resolveResult({ code, signal, diagnostics }));
  });
  return { child, finished, get diagnostics() { return diagnostics; } };
}

async function stop(process) {
  if (!process?.child.pid || process.child.exitCode !== null || process.child.signalCode !== null) return;
  process.child.kill();
  const exited = await Promise.race([process.finished.then(() => true), delay(1800, false, { ref: false })]);
  if (!exited) {
    process.child.kill('SIGKILL');
    await process.finished;
  }
}

async function browserSocket(profile, chrome) {
  for (let attempt = 0; attempt < 150; attempt++) {
    if (!chrome.child.pid || chrome.child.exitCode !== null) {
      const result = await chrome.finished;
      throw result.error ?? new Error(`Chrome stopped during startup.\n${result.diagnostics}`);
    }
    try {
      const port = (await readFile(join(profile, 'DevToolsActivePort'), 'utf8')).split('\n')[0];
      const pages = await fetch(`http://127.0.0.1:${port}/json/list`, { signal: AbortSignal.timeout(1000) });
      const page = (await pages.json()).find(target => target.type === 'page');
      if (page?.webSocketDebuggerUrl) return page.webSocketDebuggerUrl;
    } catch (error) {
      if (error.code && error.code !== 'ENOENT') throw error;
    }
    await delay(100);
  }
  throw new Error(`Chrome did not expose a DevTools page.\n${chrome.diagnostics}`);
}

async function connect(url) {
  const socket = new WebSocket(url);
  const pending = new Map();
  const events = new Map();
  const logs = [];
  let next = 0;
  const close = () => {
    for (const request of pending.values()) request.reject(new Error('Chrome disconnected from the capture.'));
    pending.clear();
    for (const event of events.values()) event.reject(new Error('Chrome disconnected from the capture.'));
    events.clear();
  };
  socket.addEventListener('close', close);
  socket.addEventListener('message', event => {
    const message = JSON.parse(event.data);
    const request = pending.get(message.id);
    if (request) {
      pending.delete(message.id);
      if (message.error) request.reject(new Error(message.error.message));
      else request.resolve(message.result);
    }
    if (message.method === 'Runtime.exceptionThrown') {
      const detail = message.params.exceptionDetails;
      logs.push(detail.exception?.description ?? detail.text);
    }
    const waiting = events.get(message.method);
    if (waiting) {
      events.delete(message.method);
      waiting.resolve(message.params);
    }
  });
  await new Promise((resolveOpen, reject) => {
    socket.addEventListener('open', resolveOpen, { once: true });
    socket.addEventListener('error', () => reject(new Error('Cannot connect to Chrome DevTools.')), { once: true });
  });
  function call(method, params = {}) {
    return new Promise((resolveRequest, reject) => {
      if (socket.readyState !== WebSocket.OPEN) {
        reject(new Error('Chrome DevTools is closed.'));
        return;
      }
      const id = ++next;
      pending.set(id, { resolve: resolveRequest, reject });
      socket.send(JSON.stringify({ id, method, params }));
    });
  }
  return {
    call,
    logs,
    close: () => socket.close(),
    waitFor(method) {
      const event = Promise.withResolvers();
      const timer = setTimeout(() => {
        events.delete(method);
        event.reject(new Error(`Timed out waiting for ${method}.`));
      }, 120_000);
      timer.unref();
      events.set(method, event);
      return event.promise.finally(() => clearTimeout(timer));
    },
    async evaluate(expression) {
      const response = await call('Runtime.evaluate', { expression, awaitPromise: true, returnByValue: true });
      if (response.exceptionDetails) {
        throw new Error(response.exceptionDetails.exception?.description ?? response.exceptionDetails.text);
      }
      return response.result.value;
    },
  };
}

async function receive(request, limit) {
  let size = 0;
  const buffers = [];
  for await (const chunk of request) {
    size += chunk.length;
    if (size > limit) throw new Error('Capture payload exceeds the size limit.');
    buffers.push(chunk);
  }
  return Buffer.concat(buffers, size);
}

function serve(dist, staging, capture) {
  return createServer(async (request, response) => {
    try {
      const url = new URL(request.url, 'http://127.0.0.1');
      if (request.method === 'POST' && url.pathname === '/_capture/audio') {
        const audio = await receive(request, 16 * 1024 * 1024);
        if (audio.toString('ascii', 0, 4) !== 'RIFF' || audio.toString('ascii', 8, 12) !== 'WAVE') {
          throw new Error('The film returned an invalid WAV soundtrack.');
        }
        await writeFile(join(staging, 'sound.wav'), audio);
        response.writeHead(204).end();
        return;
      }
      if (request.method === 'POST' && url.pathname === '/_capture/frame') {
        const frame = Number(url.searchParams.get('index'));
        if (!url.searchParams.has('index') || !Number.isInteger(frame)) throw new Error('Missing frame index.');
        const image = await receive(request, 32 * 1024 * 1024);
        if (image.length < 24 || image.toString('hex', 0, 8) !== '89504e470d0a1a0a') {
          throw new Error(`Frame ${frame} is not a PNG.`);
        }
        if (image.readUInt32BE(16) !== capture.width || image.readUInt32BE(20) !== capture.height) {
          throw new Error(`Frame ${frame} must be ${capture.width} × ${capture.height} pixels.`);
        }
        const write = capture.pending.then(async () => {
          if (frame === capture.indices[capture.position - 1]) return;
          const expected = capture.indices[capture.position];
          if (frame !== expected) throw new Error(`Expected frame ${expected}, got ${frame}.`);
          if (stills.has(frame)) await writeFile(join(staging, stills.get(frame)), image);
          if (capture.encoder) {
            const stream = capture.encoder.child.stdin;
            await new Promise((written, reject) => stream.write(image, error => error ? reject(error) : written()));
          }
          capture.position++;
          if (capture.position % 30 === 0 || capture.position === capture.indices.length) {
            console.log(`Captured ${capture.position}/${capture.indices.length} frames`);
          }
        });
        capture.pending = write.catch(() => {});
        await write;
        response.writeHead(204).end();
        return;
      }
      if (request.method !== 'GET' && request.method !== 'HEAD') {
        response.writeHead(405).end();
        return;
      }
      const path = url.pathname === '/' ? '/index.html' : decodeURIComponent(url.pathname);
      const file = resolve(dist, `.${path}`);
      if (!file.startsWith(dist + sep)) {
        response.writeHead(403).end();
        return;
      }
      const info = await stat(file).catch(() => null);
      if (!info?.isFile()) {
        response.writeHead(404).end();
        return;
      }
      response.writeHead(200, {
        'Content-Type': contentTypes[extname(file)] ?? 'application/octet-stream',
        'Content-Length': info.size,
        'Cache-Control': 'no-store',
      });
      if (request.method === 'HEAD') response.end();
      else createReadStream(file).on('error', error => response.destroy(error)).pipe(response);
    } catch (error) {
      if (!response.headersSent) response.writeHead(500, { 'Content-Type': 'text/plain' });
      response.end(error.message);
    }
  });
}

async function post(path, body) {
  let response;
  for (let attempt = 0; attempt < 4; attempt++) {
    try {
      response = await fetch(path, { method: 'POST', body, cache: 'no-store', signal: AbortSignal.timeout(30_000) });
      break;
    } catch (error) {
      if (attempt === 3) throw new Error(`${path}: ${error.message}`, { cause: error });
      await new Promise(retry => setTimeout(retry, 120 * (attempt + 1)));
    }
  }
  if (!response.ok) throw new Error(`${path}: ${await response.text()}`);
}

async function openFilm() {
  const deadline = performance.now() + 90_000;
  while (!window.film && performance.now() < deadline) {
    if (window.filmError) throw new Error(window.filmError);
    await new Promise(resolveReady => setTimeout(resolveReady, 100));
  }
  const film = window.film;
  if (!film) throw new Error('The live film did not expose its capture API.');
  const gl = film.canvas.getContext('webgl2');
  const debug = gl?.getExtension('WEBGL_debug_renderer_info');
  return {
    width: film.width, height: film.height, fps: film.fps, frameCount: film.frameCount,
    renderer: debug ? gl.getParameter(debug.UNMASKED_RENDERER_WEBGL) : gl?.getParameter(gl.RENDERER),
  };
}

async function captureFrames(indices) {
  for (const index of indices) {
    window.film.drawFrame(index);
    const png = await new Promise((resolveImage, reject) => {
      window.film.canvas.toBlob(image => image ? resolveImage(image) : reject(new Error('Canvas PNG capture failed.')), 'image/png');
    });
    await post(`/_capture/frame?index=${index}`, png);
  }
}

async function main() {
  const { values } = parseArgs({ options: {
    dist: { type: 'string', default: join(project, 'webApp/build/dist/js/productionExecutable') },
    out: { type: 'string', default: join(project, 'deliverables') },
    browser: { type: 'string' },
    angle: { type: 'string', default: 'auto' },
    'stills-only': { type: 'boolean' },
    help: { type: 'boolean', short: 'h' },
  } });
  if (values.help) {
    console.log('node tools/export.mjs [--dist <browser bundle>] [--out <directory>] [--browser <Chrome executable>] [--angle <auto|metal|swiftshader>] [--stills-only]');
    return;
  }
  if (!['auto', 'metal', 'swiftshader'].includes(values.angle)) throw new Error('Use auto, metal or swiftshader for --angle.');
  const browser = values.browser ?? process.env.CHROME_PATH ?? (process.platform === 'darwin'
    ? '/Applications/Google Chrome.app/Contents/MacOS/Google Chrome' : 'chromium');
  const dist = resolve(values.dist);
  const out = resolve(values.out);
  await stat(join(dist, 'index.html')).catch(() => { throw new Error(`Build the web application first. Missing ${join(dist, 'index.html')}`); });
  await mkdir(out, { recursive: true });
  const staging = await mkdtemp(join(out, '.capture-'));
  let profile, chrome, cdp, server;
  const capture = { indices: [], position: 0, width: 0, height: 0, encoder: null, pending: Promise.resolve() };
  try {
    profile = await mkdtemp(join(tmpdir(), 'bus-stop-chrome-'));
    server = serve(dist, staging, capture);
    const listening = once(server, 'listening');
    server.listen(0, '127.0.0.1');
    await listening;
    const angle = values.angle === 'auto' ? [] : ['--use-gl=angle', `--use-angle=${values.angle}`];
    if (values.angle === 'swiftshader') angle.push('--enable-unsafe-swiftshader');
    chrome = launch(browser, [
      '--headless=new', '--remote-debugging-port=0', `--user-data-dir=${profile}`,
      '--disable-background-networking', '--disable-renderer-backgrounding', '--no-first-run',
      '--no-default-browser-check', '--no-proxy-server', '--window-size=1920,1080', ...angle, 'about:blank',
    ], ['ignore', 'ignore', 'pipe']);
    cdp = await connect(await browserSocket(profile, chrome));
    await cdp.call('Page.enable');
    await cdp.call('Runtime.enable');
    const url = `http://127.0.0.1:${server.address().port}/?capture=1`;
    await Promise.all([
      cdp.waitFor('Page.loadEventFired'),
      cdp.call('Page.navigate', { url }).then(navigation => {
        if (navigation.errorText) throw new Error(navigation.errorText);
      }),
    ]);
    let format;
    try {
      format = await cdp.evaluate(`(${openFilm})()`);
    } catch (error) {
      if (cdp.logs.length) console.error(cdp.logs.join('\n'));
      throw error;
    }
    const { width, height, fps, frameCount, renderer } = format;
    if (![width, height, fps, frameCount].every(value => Number.isInteger(value) && value > 0)) {
      throw new Error('The film must supply a valid width, height, frame rate and frame count.');
    }
    if (frameCount <= Math.max(...stills.keys())) throw new Error('The film is shorter than the selected stills.');
    console.log(`${width} × ${height} at ${fps} fps, ${frameCount} frames${renderer ? ` · ${renderer}` : ''}`);
    capture.width = width;
    capture.height = height;
    capture.indices = values['stills-only'] ? [...stills.keys()] : Array.from({ length: frameCount }, (_, frame) => frame);
    if (!values['stills-only']) {
      await cdp.evaluate(`(${post})('/_capture/audio', window.film.wav())`);
      capture.encoder = launch(process.env.FFMPEG ?? 'ffmpeg', [
        '-hide_banner', '-loglevel', 'error', '-y', '-f', 'image2pipe', '-framerate', String(fps),
        '-c:v', 'png', '-i', 'pipe:0', '-i', join(staging, 'sound.wav'),
        '-map', '0:v:0', '-map', '1:a:0', '-frames:v', String(frameCount),
        '-c:v', 'libx264', '-preset', 'medium', '-crf', '16', '-pix_fmt', 'yuv420p',
        '-vf', 'scale=out_color_matrix=bt709', '-colorspace', 'bt709', '-color_primaries', 'bt709', '-color_trc', 'bt709',
        '-c:a', 'aac', '-b:a', '192k', '-t', String(frameCount / fps), '-movflags', '+faststart', join(staging, movie),
      ], ['pipe', 'ignore', 'pipe']);
    }
    await cdp.evaluate(`(async () => {
      const post = ${post};
      await (${captureFrames})(${JSON.stringify(capture.indices)});
    })()`);
    if (capture.position !== capture.indices.length) throw new Error('Chrome returned an incomplete frame sequence.');
    if (capture.encoder) {
      capture.encoder.child.stdin.end();
      const result = await capture.encoder.finished;
      if (result.error || result.code !== 0) throw result.error ?? new Error(`FFmpeg failed.\n${result.diagnostics}`);
    }
    const stillDir = join(out, 'stills');
    await mkdir(stillDir, { recursive: true });
    for (const name of stills.values()) await rename(join(staging, name), join(stillDir, name));
    if (capture.encoder) {
      await rename(join(staging, movie), join(out, movie));
      console.log(join(out, movie));
    }
    console.log(stillDir);
  } catch (error) {
    const diagnostics = capture.encoder?.diagnostics;
    if (diagnostics) console.error(diagnostics);
    throw error;
  } finally {
    cdp?.close();
    server?.close();
    await Promise.all([stop(chrome), stop(capture.encoder)]);
    if (profile) await rm(profile, { recursive: true, force: true });
    await rm(staging, { recursive: true, force: true });
  }
}

main().catch(error => {
  console.error(error.message);
  process.exitCode = 1;
});
