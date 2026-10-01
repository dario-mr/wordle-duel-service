# Two-account gameplay load test

This reuses two existing Google accounts, with one independent room per k6 virtual user (VU). VUs
share the same two sessions, so this creates concurrent gameplay activity, not more distinct users.
The rooms and memberships remain in the app; a successful rematch clears each match's rounds,
guesses, and chat so its room can be reused. The script does not access PostgreSQL or Redis
directly.

## 1. Capture the two app sessions

1. Sign in to the app as account A in one browser profile and account B in another.
2. For each account, use DevTools Network to open the authenticated GET /api/v1/users/me response
   and copy its user ID.
3. In DevTools Storage/Application → Cookies, copy both cookie values for each account:
   __Host-wd_session and WD-XSRF-TOKEN. The runner has these cookie names fixed for production.
4. Keep the credentials outside the repository. Create a private config directory and edit the file:

~~~sh
mkdir -p "$HOME/.config/wordle-duel"
chmod 700 "$HOME/.config/wordle-duel"
touch "$HOME/.config/wordle-duel/session.json"
chmod 600 "$HOME/.config/wordle-duel/session.json"
open -e "$HOME/.config/wordle-duel/session.json"
chmod 600 "$HOME/.config/wordle-duel/session.json"
~~~

Use this content:

~~~json
{
  "users": [
    {
      "id": "<account A id>",
      "pair": 0,
      "side": "A",
      "sessionId": "<account A __Host-wd_session value>",
      "csrfToken": "<account A WD-XSRF-TOKEN value>"
    },
    {
      "id": "<account B id>",
      "pair": 0,
      "side": "B",
      "sessionId": "<account B __Host-wd_session value>",
      "csrfToken": "<account B WD-XSRF-TOKEN value>"
    }
  ]
}
~~~

Treat both cookie values like passwords; do not paste them into chat or commit them. Refresh them by
signing in again when they expire. The script checks each session against /api/v1/users/me, then
sends that account's session and CSRF cookies with the gameplay requests.

## Parameters

| Parameter           | Default / range | What it controls                                                                                                                                                                                                     |
|---------------------|-----------------|----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| `BASE_URL`          | Required        | The approved production load-test URL, including `/_load-test/wordle-duel-service`.                                                                                                                                  |
| `APPROVED_BASE_URL` | Required        | Must exactly match `BASE_URL`; the script exits if they differ.                                                                                                                                                      |
| `SESSION_FILE`      | Required        | Path to the JSON file containing the two account IDs and session/CSRF cookie values.                                                                                                                                 |
| `ROOM_IDS`          | Optional        | JSON array of existing room IDs. The script uses up to `MAX_VUS`; each room must still exist, contain both accounts, and be an active match at round one. It creates more if needed. If unset, it creates all rooms. |
| `MAX_VUS`           | `5` (1–100)     | Peak concurrent k6 virtual users (VUs). Each VU plays one room; all VUs share the same two accounts.                                                                                                                 |
| `RAMP_SECONDS`      | `30` (1–60)     | Seconds to ramp from 1 VU to `MAX_VUS`.                                                                                                                                                                              |
| `HOLD_SECONDS`      | `60` (1–300)    | Seconds to hold at `MAX_VUS` after the ramp.                                                                                                                                                                         |
| `THINK_MS`          | `1000` (0–5000) | Delay before each guess. Lower values increase request activity.                                                                                                                                                     |

After a clean 10-VU run, use 15 VUs with a 30-second ramp and 60-second hold. Increase toward 20
only after checking production impact.

## 2. Run a short ramp

Install k6, then set the allowlisted load-test URL, including its route prefix:

~~~sh
export BASE_URL='https://wordle-duel.dariolab.com/_load-test/wordle-duel-service'
export APPROVED_BASE_URL="$BASE_URL"
export SESSION_FILE="$HOME/.config/wordle-duel/session.json"
MAX_VUS=5 RAMP_SECONDS=30 HOLD_SECONDS=60 THINK_MS=1000 \
  k6 run load-tests/load.js
~~~

This ramps from 1 to 5 concurrent matches over 30 seconds, then holds for 60 seconds. It lets active
matches finish for up to two more minutes. Each VU owns one room. If ROOM_IDS is unset, setup
creates the required rooms through the app API and prints their IDs. Save the printed JSON value and
reuse the same rooms:

~~~sh
export ROOM_IDS='["<room 1 UUID>","<room 2 UUID>","<room 3 UUID>","<room 4 UUID>","<room 5 UUID>"]'
MAX_VUS=20 RAMP_SECONDS=10 HOLD_SECONDS=60 THINK_MS=0 \
  k6 run load-tests/load.js
~~~

Before running, sync the Dockmaster change. The special route is limited to laptop IP 86.49.252.100
and still passes through CrowdSec; it bypasses only the app's 10-requests/second middleware. Update
the allowlist if the laptop's public IP changes.

A successful run leaves each room ready for reuse. The two user accounts are never created, changed,
or deleted. If a run fails mid-match, that VU's room may need to be finished/rematched in the app
before reuse, or deleted by an admin.
