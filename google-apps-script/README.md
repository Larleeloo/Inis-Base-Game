# Inis online backend — Google Apps Script

The Android app plays Inis online by reading and writing one JSON file per game in
**your Google Drive**. This folder contains the small Google Apps Script web app that
does that reading and writing. You deploy it once; every player then uses the same URL.

No player needs a Google account — only you, the person hosting the games.

## Deploying (one time, ~5 minutes)

1. Go to <https://script.google.com> and sign in with the Google account whose Drive
   should store the games.
2. Click **New project**.
3. Delete the sample code in the editor and paste the entire contents of `Code.gs`
   from this folder.
4. (Optional) To store games in a specific Drive folder, put that folder's ID in the
   `FOLDER_ID` line at the top. Otherwise a folder named **"Inis Games"** is created
   automatically in My Drive.
5. Click **Deploy → New deployment**.
6. Click the gear next to *Select type* and choose **Web app**.
7. Set:
   - **Description**: anything, e.g. `Inis backend`
   - **Execute as**: **Me** (your account — this is what lets the script write to your Drive)
   - **Who has access**: **Anyone**
8. Click **Deploy**, authorize the permissions it asks for (Drive access), and copy
   the **Web app URL**. It looks like:
   `https://script.google.com/macros/s/AKfycb.../exec`
9. In the Inis Android app, open **Settings** and paste that URL into
   **Server URL**. Share the same URL with the people you play with — they paste it
   into their app too.

To verify the deployment, open the URL in a browser: you should see
`{"ok":true,"service":"inis-games",...}`.

## Updating the script later

Edit the code at script.google.com, then **Deploy → Manage deployments → Edit
(pencil) → Version: New version → Deploy**. The URL stays the same.

## How it works

- Each game is a file `INIS_<CODE>.json` in the games folder, containing
  `{"version": N, "state": {...}}`.
- The app POSTs JSON commands (`create`, `get`, `put`) to the web app URL.
- `put` uses optimistic concurrency: it fails with `conflict` if someone else wrote
  first, and the app then reloads and retries. A script-wide lock makes each
  operation atomic.
- Deleting a game = deleting its file in Drive.

## Privacy note

The full game state (including hands) is stored in the JSON so any player could
technically open the file and peek. The app only shows each player their own hand —
this is a trust-based setup for playing with friends.
