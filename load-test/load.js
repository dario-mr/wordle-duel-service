import http from 'k6/http';
import {check, sleep} from 'k6';

const baseUrl = (__ENV.BASE_URL || '').replace(/\/+$/, '');
const approvedBaseUrl = (__ENV.APPROVED_BASE_URL || '').replace(/\/+$/, '');
const sessionFile = __ENV.SESSION_FILE || '';
const sessionCookieName = '__Host-wd_session';
const csrfCookieName = 'WD-XSRF-TOKEN';
const csrfHeaderName = 'X-WD-XSRF-TOKEN';

function integerEnv(name, fallback, min, max) {
  const raw = __ENV[name];
  if (raw === undefined || raw === '') {
    return fallback;
  }
  if (!/^\d+$/.test(raw)) {
    throw new Error(name + ' must be an integer');
  }
  const value = Number(raw);
  if (value < min || value > max) {
    throw new Error(name + ' must be between ' + min + ' and ' + max);
  }
  return value;
}

const maxVus = integerEnv('MAX_VUS', 5, 1, 100);
const rampSeconds = integerEnv('RAMP_SECONDS', 30, 1, 60);
const holdSeconds = integerEnv('HOLD_SECONDS', 60, 1, 300);
const thinkMs = integerEnv('THINK_MS', 1000, 0, 5000);

if (!baseUrl || baseUrl !== approvedBaseUrl || /[?#]/.test(baseUrl)) {
  throw new Error('Set BASE_URL to the exact approved production URL in APPROVED_BASE_URL');
}
if (!/^https:\/\/[^/]+\/_load-test\/wordle-duel-service$/.test(baseUrl)) {
  throw new Error('BASE_URL must be the allowlisted HTTPS /_load-test/wordle-duel-service route');
}
if (!sessionFile) {
  throw new Error('Set SESSION_FILE to the local session manifest');
}

const manifest = JSON.parse(open(sessionFile));
if (!manifest || typeof manifest !== 'object' || !Array.isArray(manifest.users)) {
  throw new Error('SESSION_FILE must contain a users array');
}
const pair = manifest.users.filter((user) => user.pair === 0);
const playerA = pair.find((user) => user.side === 'A');
const playerB = pair.find((user) => user.side === 'B');

if (pair.length !== 2 || !playerA || !playerB ||
    [playerA, playerB].some((user) => typeof user.id !== 'string' ||
        typeof user.sessionId !== 'string' || !user.id || !user.sessionId ||
        /[;\r\n]/.test(user.sessionId) ||
        typeof user.csrfToken !== 'string' || !user.csrfToken ||
        /[;\r\n]/.test(user.csrfToken)) ||
    playerA.id === playerB.id ||
    playerA.sessionId === playerB.sessionId) {
  throw new Error('SESSION_FILE must contain an A/B pair with user IDs, session cookie values, and CSRF cookie values');
}

let configuredRoomIds = [];
if (__ENV.ROOM_IDS) {
  try {
    configuredRoomIds = JSON.parse(__ENV.ROOM_IDS);
  } catch (_) {
    throw new Error('ROOM_IDS must be a JSON array of room UUIDs');
  }
  const uuid = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
  if (!Array.isArray(configuredRoomIds) || configuredRoomIds.length < maxVus ||
      configuredRoomIds.some((id) => typeof id !== 'string' || !uuid.test(id)) ||
      new Set(configuredRoomIds).size !== configuredRoomIds.length) {
    throw new Error('ROOM_IDS must contain at least MAX_VUS unique room UUIDs');
  }
}

const guesses = ['FUOCO', 'TERRA', 'VENTO', 'MAREE', 'SALTO', 'MAMMA', 'FIORE', 'CARTA', 'PENNA'];
const rounds = 5;

export const options = {
  scenarios: {
    gameplay: {
      executor: 'ramping-vus',
      startVUs: 1,
      stages: [
        {duration: rampSeconds + 's', target: maxVus},
        {duration: holdSeconds + 's', target: maxVus},
      ],
      gracefulRampDown: '2m',
      gracefulStop: '2m',
    },
  },
  thresholds: {
    http_req_failed: ['rate<0.01'],
    checks: ['rate==1'],
  },
};

function failUnless(condition, message) {
  const ok = check(Boolean(condition), {[message]: (value) => value === true});
  if (!ok) {
    throw new Error(message);
  }
}

function cookie(user, csrfToken) {
  const values = [sessionCookieName + '=' + user.sessionId];
  if (csrfToken) {
    values.push(csrfCookieName + '=' + csrfToken);
  }
  return values.join('; ');
}

function expectStatus(response, expectedStatus, operation, method, path) {
  if (response.status !== expectedStatus) {
    const body = typeof response.body === 'string' ? response.body : '';
    const contentType = response.headers['Content-Type'] || response.headers['content-type'] || '';
    const traceId = response.headers['X-Trace-Id'] || response.headers['x-trace-id'] || '';
    const detail = [
      method && path ? 'request=' + method + ' ' + path : '',
      'status=' + response.status,
      'expected=' + expectedStatus,
      contentType ? 'content_type=' + contentType : '',
      traceId ? 'trace_id=' + traceId : '',
      response.error ? 'error=' + response.error + ', error_code=' + response.error_code : '',
      'body=' + JSON.stringify(body.slice(0, 2000)) + (body.length > 2000 ? ' (truncated)' : ''),
    ].filter(Boolean).join(', ');
    failUnless(false, operation + ' failed (' + detail + ')');
  }
  return response;
}

function request(user, method, path, body, expectedStatus, operation) {
  const headers = {
    Accept: 'application/json',
    Cookie: cookie(user, user.csrfToken),
  };
  if (body !== null) {
    headers['Content-Type'] = 'application/json';
    body = JSON.stringify(body);
  }
  if (method !== 'GET') {
    headers[csrfHeaderName] = user.csrfToken;
  }

  return expectStatus(http.request(method, baseUrl + path, body, {
    headers,
    redirects: 0,
    timeout: '15s',
  }), expectedStatus, operation, method, path);
}

function authenticate(user) {
  const response = http.get(baseUrl + '/api/v1/users/me', {
    headers: {Cookie: cookie(user, user.csrfToken)},
    redirects: 0,
    timeout: '15s',
  });
  expectStatus(response, 200, 'get_me', 'GET', '/api/v1/users/me');
  failUnless(response.json('id') === user.id, 'Session does not belong to the configured user ID');
  return user;
}

function getRoom(user, roomId) {
  const room = request(user, 'GET', '/api/v1/rooms/' + roomId, null, 200, 'get_room').json();
  failUnless(room.id === roomId, 'App returned a different room');
  return room;
}

function validateRoom(a, b, roomId) {
  for (const player of [a, b]) {
    const room = getRoom(player, roomId);
    failUnless(room.status === 'IN_PROGRESS' && Array.isArray(room.players) &&
        room.players.length === 2 && room.currentRound &&
        room.currentRound.roundNumber === 1,
        'Room must be an active two-player match at round one');
  }
}

function createRoom(a, b) {
  const created = request(a, 'POST', '/api/v1/rooms', {
    language: 'IT',
    rounds,
  }, 201, 'create_room');
  const roomId = created.json('id');
  failUnless(roomId, 'Create-room response omitted its room ID');

  const joined = request(b, 'POST', '/api/v1/rooms/' + roomId + '/join', {}, 200, 'join_room');
  failUnless(joined.json('status') === 'IN_PROGRESS', 'Joining did not start the match');
  return roomId;
}

export function setup() {
  const a = authenticate(playerA);
  const b = authenticate(playerB);
  const roomIds = configuredRoomIds.length
      ? configuredRoomIds.slice(0, maxVus)
      : [];

  while (roomIds.length < maxVus) {
    const roomId = createRoom(a, b);
    roomIds.push(roomId);
    console.log('Created reusable test room: ' + roomId);
  }
  for (const roomId of roomIds) {
    validateRoom(a, b, roomId);
  }

  console.log('ROOM_IDS=' + JSON.stringify(roomIds));
  return {a, b, roomIds};
}

function playRound(user, roomId, roundNumber) {
  let status = 'PLAYING';
  for (let attempt = 0; attempt < 6 && status === 'PLAYING'; attempt += 1) {
    sleep(thinkMs / 1000);
    const word = guesses[(roundNumber + attempt - 1) % guesses.length];
    const response = request(user, 'POST', '/api/v1/rooms/' + roomId + '/guess',
        {word}, 200, 'guess');
    const room = response.json('room');
    const currentRound = room && room.currentRound;
    failUnless(room && room.id === roomId && currentRound &&
        currentRound.roundNumber === roundNumber,
        'Guess response did not contain the expected round');
    status = currentRound.playerStatus;
    failUnless(status === 'PLAYING' || status === 'WON' || status === 'LOST',
        'Guess response contained an unexpected player status');
  }
  failUnless(status !== 'PLAYING', 'Player did not finish the round in six guesses');
}

export default function (data) {
  const roomId = data.roomIds[__VU - 1];
  const {a, b} = data;

  for (let round = 1; round <= rounds; round += 1) {
    for (const player of [a, b]) {
      playRound(player, roomId, round);
      if (round < rounds) {
        const next = request(player, 'POST', '/api/v1/rooms/' + roomId + '/next', {}, 200, 'next_round');
        const room = next.json();
        failUnless(room.currentRound && room.currentRound.roundNumber === round + 1,
            'Player did not advance to the next round');
      }
    }
  }

  for (const player of [a, b]) {
    failUnless(getRoom(player, roomId).status === 'MATCH_FINISHED',
        'Both players did not finish the match');
  }

  request(a, 'POST', '/api/v1/rooms/' + roomId + '/rematch', null, 200, 'rematch_a');
  request(b, 'POST', '/api/v1/rooms/' + roomId + '/rematch', null, 200, 'rematch_b');
  const readyRoom = getRoom(a, roomId);
  failUnless(readyRoom.status === 'IN_PROGRESS' && readyRoom.currentRound &&
      readyRoom.currentRound.roundNumber === 1,
      'Room was not reset for reuse');
}
