/**
 * Inis — online game storage backend (Google Apps Script).
 *
 * This web app stores one JSON file per game in a Google Drive folder and lets the
 * Android app create, read and update games. All game rules run inside the app; this
 * script is deliberately a dumb, safe storage box with optimistic concurrency.
 *
 * See README.md in this folder for step-by-step deployment instructions.
 */

/**
 * OPTIONAL: paste a Drive folder ID between the quotes to store games in a specific
 * folder. Leave empty to auto-create/use a folder named "Inis Games" in My Drive.
 */
var FOLDER_ID = '';

var FOLDER_NAME = 'Inis Games';
var CODE_ALPHABET = 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789'; // no 0/O/1/I
var CODE_LENGTH = 5;

/** Health check: open the /exec URL in a browser to see {"ok":true}. */
function doGet() {
  return jsonResponse({ ok: true, service: 'inis-games', time: new Date().toISOString() });
}

/**
 * All operations arrive as POSTed JSON (sent as text/plain to avoid preflight):
 *   {op:"create", state:{...}}                        -> {ok, code, version}
 *   {op:"get",    code, sinceVersion?}                -> {ok, version, state} | {ok, unchanged:true, version}
 *   {op:"put",    code, baseVersion, state}           -> {ok, version} | {ok:false, conflict:true, version, state}
 */
function doPost(e) {
  var lock = LockService.getScriptLock();
  lock.waitLock(20000);
  try {
    var body = JSON.parse(e.postData.contents);
    switch (body.op) {
      case 'create':
        return opCreate(body);
      case 'get':
        return opGet(body);
      case 'put':
        return opPut(body);
      default:
        return jsonResponse({ ok: false, error: 'Unknown op: ' + body.op });
    }
  } catch (err) {
    return jsonResponse({ ok: false, error: String(err) });
  } finally {
    lock.releaseLock();
  }
}

// ---------------------------------------------------------------- Operations

function opCreate(body) {
  if (!body.state) return jsonResponse({ ok: false, error: 'Missing state' });
  var folder = gamesFolder();
  var code = freshCode(folder);
  var doc = { version: 1, state: body.state };
  folder.createFile(fileName(code), JSON.stringify(doc), 'application/json');
  return jsonResponse({ ok: true, code: code, version: 1 });
}

function opGet(body) {
  var file = findGame(body.code);
  if (!file) return jsonResponse({ ok: false, error: 'No game with code ' + body.code });
  var doc = JSON.parse(file.getBlob().getDataAsString());
  if (body.sinceVersion != null && doc.version === body.sinceVersion) {
    return jsonResponse({ ok: true, unchanged: true, version: doc.version });
  }
  return jsonResponse({ ok: true, version: doc.version, state: doc.state });
}

function opPut(body) {
  if (!body.state) return jsonResponse({ ok: false, error: 'Missing state' });
  var file = findGame(body.code);
  if (!file) return jsonResponse({ ok: false, error: 'No game with code ' + body.code });
  var doc = JSON.parse(file.getBlob().getDataAsString());
  if (doc.version !== body.baseVersion) {
    // Someone else wrote first: hand back the current truth so the client can rebase.
    return jsonResponse({
      ok: false,
      conflict: true,
      version: doc.version,
      state: doc.state,
    });
  }
  var next = { version: doc.version + 1, state: body.state };
  file.setContent(JSON.stringify(next));
  return jsonResponse({ ok: true, version: next.version });
}

// ------------------------------------------------------------------ Helpers

function gamesFolder() {
  if (FOLDER_ID) return DriveApp.getFolderById(FOLDER_ID);
  var it = DriveApp.getFoldersByName(FOLDER_NAME);
  if (it.hasNext()) return it.next();
  return DriveApp.createFolder(FOLDER_NAME);
}

function fileName(code) {
  return 'INIS_' + code + '.json';
}

function findGame(code) {
  if (!code) return null;
  var it = gamesFolder().getFilesByName(fileName(String(code).toUpperCase()));
  return it.hasNext() ? it.next() : null;
}

function freshCode(folder) {
  for (var attempt = 0; attempt < 50; attempt++) {
    var code = '';
    for (var i = 0; i < CODE_LENGTH; i++) {
      code += CODE_ALPHABET.charAt(Math.floor(Math.random() * CODE_ALPHABET.length));
    }
    if (!folder.getFilesByName(fileName(code)).hasNext()) return code;
  }
  throw new Error('Could not generate a unique game code');
}

function jsonResponse(obj) {
  return ContentService.createTextOutput(JSON.stringify(obj)).setMimeType(
    ContentService.MimeType.JSON
  );
}
