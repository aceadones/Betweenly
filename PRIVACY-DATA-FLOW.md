# Betweenly: where does my data go?

Written so a person or an AI can answer that from this repo. Status: version 0.0.1, package `com.nextlayer.betweenly`. Every network call in the Kotlin, Rust, and Worker code is tagged `DATA-FLOW:`.

The product name is Betweenly. The Cloudflare Worker name in `relay/wrangler.toml` is still `loviedowpie-relay`. The GitHub repository `scripts/release.sh` publishes to is still `aceadones/Betweenly`. Pair traffic goes to the relay URL baked in at build time (`relay.url`). An update check may also read the public GitHub releases API for that repo. A private repo (401, 403, or 404) is ignored.

## How a message is wrapped

1. JSON, UTF-8.
2. A 2-byte big-endian length, then zero padding out to a multiple of 512 bytes. JSON larger than 65,535 bytes is refused. Profile avatars are dropped earlier, at 65,000 bytes of JSON.
3. XChaCha20-Poly1305 under the pair’s session key. On the wire: 24-byte nonce, 8-byte counter, then ciphertext including a 16-byte tag. The counter is the additional data.
4. A short message is 512 bytes of padded plaintext and **560 bytes** of ciphertext. The relay accepts a blob up to 96 KB.

The session is 80 bytes (32-byte key, send counter, receive counter, 16-byte inbox, 16-byte outbox), stored with AES-256-GCM in the Android Keystore (alias `betweenly_wrap`). Domain separation for HKDF and SPAKE2 is the string `betweenly-v1`.

File bytes use a fresh 32-byte key, XChaCha20-Poly1305, additional data `file`, and a 24-byte nonce prepended to the ciphertext. The relay stores that blob at `/file/{id}` for 7 days, at most 24 MB. The key is base64 inside the sealed message. It is not sent on the file request.

## Who sees what

| Data | Leaves the phone? | Where | Who can read it |
|---|---|---|---|
| Location, battery, name, avatar | Yes, sealed | Relay mailbox | The paired partner. The relay stores ciphertext. |
| Pairing code | Not to the relay | The screen. Copy uses the clipboard. Share opens the Android share sheet with the code as plain text, and the app you pick receives it. | You and your partner. The relay sees a 16-byte HKDF rendezvous id and SPAKE2 messages, not the code. |
| Session key and file keys | Never in the clear | Phones, Keystore-wrapped | The two phones |
| FCM token | Yes | Relay KV `tok:{inbox}`, TLS only, 60-day TTL | The relay, and Google |
| Wake ping | Yes | Google FCM, body `{w:"1"}` | Google sees that a ping happened. The body has no message, name, or place. |
| Map tiles | Yes, when you open the map | `https://tiles.openfreemap.org/planet/<version>/{z}/{x}/{y}.pbf`, and `https://tiles.openfreemap.org/planet` about once a week for the current version | The tile host (OpenFreeMap) sees the square and your IP. Squares are never finer than zoom 14, about 2 km across, however close you look. No key, no account, no cookie. User-Agent `Betweenly/<version> (Android; com.nextlayer.betweenly)`. At most 4 downloads at once. Cached 30 MB on disk for up to 30 days. |
| Update check | Yes, at launch (at most every 6 hours) and when you tap Check for updates | Relay `/update/latest` and `/update/apk`, and `https://api.github.com/repos/aceadones/Betweenly/releases/latest` | Public release metadata and the APK. The relay sees your IP. GitHub sees your IP only when that repo answers. A 401, 403, or 404 is ignored. An APK is downloaded only after you tap Update, from the relay or from a GitHub host on the allowlist (`github.com`, `api.github.com`, `release-assets.githubusercontent.com`, `objects.githubusercontent.com`, `github-releases.githubusercontent.com`). The phone checks SHA-256 and that the APK is signed with the same certificate as this install. The Duet install button can still hand `https://github.com/aceadones/Duet/releases` to the browser. That browser request is separate. |
| Chat, reactions, replies, unsends | Yes, sealed | Relay mailbox | The partner. Unsend is an id only, and `wake` is off. |
| Attachments, drawing PNGs, wallpaper photos | Yes, sealed file plus a sealed pointer | Relay `/file/{id}` for 7 days, pointer in the mailbox | The partner, after decrypt. The key is only in the pointer. |
| Link previews | The sender’s phone fetches the site | The `https` URL in the message, then the card is sealed | The website sees the sender’s IP. The receiver does not contact the site. |
| Notification wording | No | This phone | Profile chooses the words. They are not sent. |
| Distance | No | Computed on this phone | Nobody else |
| Duet’s library, likes, and private playlists | No | Duet, on this phone | Betweenly does not read them. A shared playlist is the `plist` row below, and only as ciphertext. |
| Duet now-playing line | No | SharedPreferences `duet` on this phone | Title, artist, and playing. Not a key. Idle after 60 seconds without a new line. |
| Camera capture | No, until Send | `cacheDir/camera` | Send follows the attachment row. |

## Message types

`Wake` means the sender posts `?wake=1`, and the relay asks FCM for an empty ping if it has a token. Ciphertext for every row below is the session seal, except the file blob column.

Mailbox retention, all sealed types: `GET /box/{id}` deletes the queue. The queue holds at most 20 blobs (a 21st drops the oldest). A Durable Object alarm deletes whatever is left 24 hours after the last push to that mailbox. Pushing again slides that 24 hours.

| `t` | Fields | Plaintext size | Wake | File blob | Relay retention of the blob |
|---|---|---|---|---|---|
| `loc` | `t`, `lat`, `lon`, `acc`, `bat`, `chg`, `ts`, `live` | Short. 560-byte ciphertext. | Off for routine and live points. On for the last point when live stops. | None | Mailbox rules |
| `bat` | `t`, `bat`, `chg`, `ts` | Short. 560-byte ciphertext. | Off on a sharing tick with no fix. On when live stops and no fix was taken. | None | Mailbox rules |
| `share` | `t`, `on`, `ts` | Short. | On | None | Mailbox rules |
| `ring` | `t`, and for a call `rid` (8 hex) and `mode` = `call`. A body with only `t` still starts the alarm. | Short. | On | None | Mailbox rules |
| `ringstop` | `t`, `rid` | Short. | On | None | Mailbox rules |
| `ringack` | `t`, `rid` | Short. | Off | None | Mailbox rules |
| `ping` | `t` | Short. | On | None | Mailbox rules |
| `profile` | `t`, `name` (80), `avatar` (base64 JPEG, at most 48 KB, omitted if the JSON would pass 65,000 bytes) | Up to the mailbox cap. A photo is inside this blob, not `/file`. | On | None | Mailbox rules |
| `chat` | `t`, `id` (16 hex), `ts`, `text` (composer takes 10,000 characters, then shrinks to fit), optional `re` | Usually one 512-byte block. Long text grows by 512-byte steps. | On | None | Mailbox rules |
| `att` | `t`, `id`, `ts`, `kind` (`photo`, `video`, `sticker`, `gif`, `file`), `mime`, `name`, `size`, `fid` (32 hex), `key` (base64), `w`, `h`, `thumb` (base64 JPEG), `text` (empty), optional `re` | The pointer is small plus the thumb. The bytes are the file. | On | Ciphertext, max 24 MB stored. Chat refuses plaintext over 20 MB. Photos are JPEG, long edge 2048, before encrypt. | File: 7 days. Pointer: mailbox rules |
| `link` | `t`, `id`, `ts`, `text`, `url`, `title` (180), `desc` (300), `img` (base64 JPEG, fitted toward 320 px and 30 KB), optional `re` | The card is inside the sealed blob. Empty strings if the fetch failed. | On | None | Mailbox rules |
| `react` | `t`, `id`, `emoji` (16) | Short. The same emoji again clears that person’s reaction on the receiver. | On | None | Mailbox rules |
| `unsend` | `t`, `id` | Short. No message text. | Off | None. Local attachment files are deleted on each phone that applies it. | Mailbox rules |
| `wall` | `t`, `kind` (`default`, `color`, `image`), `color` (0–5), `fid`, `key`, `ts` | Short, unless you count the photo file. | Off | JPEG ciphertext when `kind` is `image`, plaintext cap 3 MB. | File: 7 days. Pointer: mailbox rules |
| `draw` | Layer: `t`, `ts`, `fid`, `key`, `size`, `layer` = `shared`, `page`. Full drawing: same without `layer`. New page: `t`, `op` = `newpage`, `page`, `ts`. | The PNG is the file. New page is short. | Off | PNG ciphertext, 24 MB cap. New page has no file. | File: 7 days. Pointer: mailbox rules |
| `music` | The JSON object Duet supplied. Betweenly requires `t` = `music` and refuses UTF-8 over 60,000 bytes. It does not add fields. | Rejected above 60,000 bytes, before padding. | On only when `op` is `invite`. Off for every other op. | None. Betweenly does not upload audio for this type. | Mailbox rules |
| `plist` | The JSON object Duet supplied. Betweenly requires `t` = `plist` and the same 60,000 byte cap. | Same cap. | Off | None | Mailbox rules |
| `bkkey` | `t`, `k` (base64 32-byte backup recovery key), `at` (when the key was made) | Short. | Off | None | Mailbox rules |

These JSON types never leave the phone: chat `gone` (unsend tombstone), chat `note`, and the local keys `rx`, `mx`, `gal`.

Pairing is not one of those types. It is `PUT` and `GET /pair/{rendezvous}/{a|b}`. The body is a base64 SPAKE2 message, at most 512 characters, TTL 10 minutes. Role `b` is limited to 3 writes.

## Feature notes

### Location, battery, distance

Share my location arms one inexact alarm about every 10 minutes (`AlarmManager.setAndAllowWhileIdle`). Each tick sends one `loc`, or a `bat` if there is no permission or the cached fix is older than 30 minutes. `live` is false. `wake` is off.

Live location is a foreground service. The request interval is 5 seconds and 5 metres. After three minutes in one place the interval becomes 30 seconds until you move again. A point is sent when you have moved at least 5 metres, or, if a new fix arrives, two minutes after the previous send. Those points use `wake` off. Stopping sends one `loc` with `live` false, or a `bat`, with `wake` on.

Turning sharing off sends `share` with `on` false and `wake` on, and does not send coordinates again. The partner’s phone still has the last coordinates. The map can show them as paused until unpair.

Distance is a haversine on this phone between Play services `lastLocation` and the partner’s last point. It is not uploaded. The home screen formats miles for US, GB, LR, and MM, otherwise metres under 1 km and kilometres above.

Battery percent and charging come from `BatteryManager` sticky extras on the sending phone. A separate encrypted `bat` message is sent when the percent moves by 1 or more, at most every 5 minutes, and at once when it moves by 5 or charging changes, while the process is alive. An inexact alarm about every 30 minutes sends again if the process was dead. This runs even when location sharing is off, and it does not include coordinates. `wake` is off. The partner’s screen shows that percent and how long ago it arrived. A reading an hour old or more is shown muted.

### Ring, ping, notifications

A call ring is `ring` plus `rid` and `mode` `call`, with wake. Stop is `ringstop` with wake. Dismiss on the receiver sends `ringack` with wake off. The tone is the system alarm sound, played locally, for at most two minutes.

Ping is `{"t":"ping"}` with wake. The receiver builds the notice locally.

Notification mode defaults to Off: title “Betweenly”, text “New message”. On shows the partner’s name and the decrypted text, or a short label (Photo, Video, Sticker, GIF, File, New drawing, Listen together?). A listen-together notice does not include the song title. Custom shows only the saved line (48 characters). The alarm disguise replaces the title “Alarm”; the body stays “Tap to dismiss”. The lock screen public version is “Betweenly” / “Notification” and does not include a name or the word ring. None of these strings are sent. They survive unpair. The invite’s button opens Duet, or the Duet releases page in the browser when Duet is not installed. Betweenly does not request that page itself.

Drawing notices follow that wording and can be switched off. The picture is not attached. Message mode Off still posts a notice. It changes the words. Pings are shown even while the app is in front. Other message notices are skipped while `MainActivity` is in the foreground.

### Chat and link previews

The sender strips `rx`, `mx`, and `gal` before sealing. History on this phone is `chat.db`. Each row’s JSON is Keystore AES-GCM. Attachment bytes are the same wrapping at `filesDir/attachments/{id}.bin`. The UI lists the newest 500 rows. Clear history deletes rows and attachment files on this phone only. It does not tell the partner and does not delete the wallpaper file.

A link card is fetched only by the sender: HTTPS, 3 redirects, 5 second socket timeout, 512 KB of HTML, 2 MB image, then a JPEG fitted to 320 px and about 30 KB. The User-Agent on that fetch is a mobile Chrome string. The website sees the sender’s IP and is not told the app name. The receiver gets `title`, `desc`, and `img` inside the sealed message.

“Save photos and videos to the gallery” is off by default. Auto-save and an explicit save of a photo or video write Pictures/Betweenly or Movies/Betweenly. An explicit save of another file, on Android 10 and newer, writes Downloads/Betweenly. Unpair does not delete those copies. Android 9 cannot insert that Downloads row.

### Drawing and wallpaper

A shared send uploads only that phone’s transparent layer. The composite stays local, under `filesDir/drawings/`. The drawing widget reads those files. It does not use the network. Its system update period is 30 minutes, and it also refreshes when a PNG is saved.

Wallpaper `kind` `default` or `color` is a small sealed message. `image` also uploads a JPEG of at most 3 MB. The newest `ts` wins.

### Moments, pins, layers, Dots and Boxes (0.4.0)

- Moments photos, comments, hearts, archive and delete use the same encrypted chat records as before (`fr` photo, `fcom` comment, `react`, `farch`). Nothing new leaves the phone.
- Pinned Moments (up to three) and pinned Activity tiles are stored in this phone's preferences only. The partner never sees them.
- Drawing layers and photos placed on the canvas stay on this phone. A send still uploads one encrypted flat PNG of this phone's drawing; the layers are merged before it is sent. The widget reads the saved file on the phone.
- Dots and Boxes is a shared record (`sd`, feature `dab`) with the line letters, the box owners and whose turn it is (about 60 characters), sealed like X and O.
- A new chat message now also shows a notice while the app is open on another tab. It is a local notice built from the message already on the phone.

### Duet and listen together

Betweenly does not play songs and does not read the on-phone library. Duet is a separate app. It binds locally to `MusicBridgeService`. That binder is not a network call.

When Duet asks to send, Betweenly seals the JSON and posts it with `Outbox.send`. The relay sees ciphertext. Wake is on only for a `music` object whose `op` is `invite`. Duet cannot ask Betweenly to seal a chat, a location, or any other type: those are rejected, and so is a payload over 60,000 bytes. Betweenly does not attach a file, a key, the session, or the relay URL.

The partner’s phone opens the blob inside `Inbox` and passes the JSON string to the registered Duet messenger. If no Duet is registered, a `music` invite posts a local notice and every other `music` or `plist` payload is dropped. The notice uses `NotificationTexts`. Default mode is content-free. The button opens Duet, or `https://github.com/aceadones/Duet/releases` in the system browser. Betweenly’s HTTP client does not request that page.

`STATUS` back to Duet is `paired`, the partner’s name, and `partnerOnline` set to the string `unknown`. It is sent when Duet registers and when that pair or name changes. It is local IPC.

The Activity card stores the latest title, artist, playing flag, and arrival time in SharedPreferences `duet`. Nothing in that file is uploaded. A line with no update for 60 seconds is shown as idle. The card re-reads on resume and when Duet pushes a line. It does not poll.

On each process start, Betweenly deletes `betweenly-music.db`, `filesDir/music`, and `cacheDir/music` if an older build left them. That delete does not use the network. A file key from the old player does not stay past the next launch.

### Updates and FCM

`/update/latest` is public JSON (`versionCode`, `versionName`, `sha256`, `size`, `notes`). `/update/apk` is the public APK. The same check reads the public GitHub releases API for `aceadones/Betweenly`. A 401, 403, or 404 is ignored and does not crash. The phone checks SHA-256 and the signing certificate before it offers the installer. A quiet check runs at most once every 6 hours. Nothing about the pair is sent. Version code is compared first.

The FCM token is registered with Google only when the four `fcm.*` build fields are set. It is then `PUT /token/{inbox}`. The worker stores it for 60 days and uses it only to send `{w:"1"}`. Analytics collection is off in the manifest, and FCM auto-init is off.

## Not used

No analytics, no ads, no accounts, no Firebase Analytics, no Google Maps SDK, no phone number, no email. The app does not log message text, keys, or coordinates. `allowBackup` is false, and backup and device-transfer rules exclude the whole app data directory.

## Data at rest

See the table in [README.md](README.md#data-at-rest). In short: the session and the chat bodies are encrypted with the Keystore. Drawings and the wallpaper JPEG are app-private files. Unpair deletes the session, partner profile, partner location, chat database, attachments, wallpaper, and drawings. It keeps your name, your photo, the FCM token, notification wording, the animation switch, the last update-check time, the saved update offer, and the Duet now-playing line. It clears this phone’s last-sent battery sample so the next pair sends a fresh one. The next process start deletes a leftover music database and song copies from an older build. Unpair does not delete map tiles, gallery copies, or the onboarding-done flag.

## Code map

- `core/`: cryptography only. No network and no disk. `core/examples/partner.rs` is a desktop test partner and does talk to the relay, through `curl`. Its `loc` command sends `wake`. The phone’s routine `loc` does not.
- `relay/`: opaque blobs, ciphertext files for 7 days, FCM tokens, public update objects.
- `android/`: the only phone code that touches GPS, the network, and storage.
- `scripts/release.sh`: a developer uploads the public APK. Phones do not run it.
- `ui/PrivacyScreen.kt`: a short in-app summary. It does not list chat, files, or the 7-day file TTL. This file is the exhaustive one.

## In-app video player (0.4.3)

Playing a chat video decrypts it into the app's private cache (`cache/chat-open`) so the system VideoView can read it. Nothing leaves the phone. The file is deleted when the player closes, and the folder is also wiped on unpair. "Open in another app" is the only path that hands the file to another app, and only when you tap it.

## Notification reply and mute (0.4.4)

The Reply button on a message notice sends your text as an ordinary chat message through the same encrypted path as typing in the chat (see ChatController). The receiver is not exported. Mute is two timestamps in a private preferences file on this phone (`notice_mute`); nothing is sent to the relay or your partner, and it cannot be set longer than 6 hours ahead. The Ring alarm is never muted.

## Lock screen (0.4.5)

The app is not allowed to show over the lock screen or turn the screen on, except while the Ring alarm is sounding on this phone (so it can be stopped). It is put back behind the lock screen when the alarm ends. No data moves.

## App lock (0.5.0)

Nothing leaves the phone. The PIN is never stored: only a salted PBKDF2 hash that is also signed with a key in the Android Keystore (it cannot be exported, so copying the file off the phone does not allow offline guessing). The wrong-try counters and block timers are saved in a private preferences file (`app_lock`) and use the phone's running clock, so closing the app or changing the date does not reset a block. Fingerprint uses Android's own prompt: the app only learns "matched" or "not", never the fingerprint. While locked, the app hides its picture in the recent-apps list (and blocks screenshots on Android 12 and older). Notices, the widget, and a notification Reply still work while locked; they do not open the app.

## Emoji styles (0.5.1)

Nothing is downloaded until you tap Download in Settings > Emoji style. That makes one HTTPS request to GitHub for a public font file (no account, no id, nothing about you). The file is checked against a fixed SHA-256 in the code; a mismatch is thrown away. It is stored in the app's private files and used only to draw emoji inside the app. Delete removes it.

## Forgot PIN (0.5.2)

"Forgot PIN?" sends your partner one small encrypted message with a random request id, plus an empty wake ping, like any other message. Their answer (yes or no, with the same id) comes back the same way. The PIN is never sent and your partner never learns it; approval simply deletes the PIN on your phone. The answer is accepted only if you have a request waiting with that exact id, less than an hour old, and only once. Only your partner can answer, because only they hold the chat keys. The prompt on their phone makes them type a sentence with your name before Approve works.

## Encrypted backup (0.6.0)

A backup is one file made on the phone and saved where the person chooses (Drive, a PC, a memory stick, or a folder for the automatic mode). The app uses Android's own file picker, so it gets no Google account, uses no Google library, and sends the file nowhere itself.

- **What it holds:** chat messages and their photos, videos and files, saved drawings, the chat wallpaper and app background, the person's own settings (name, photo, looks, bubble colors, notice wording) and the pet. **It never holds:** the pairing keys or session, the location, the app-lock PIN, or any Keystore key. A stolen file cannot act as you.
- **How it is locked:** the phone makes one random 256-bit recovery key and shows it as 24 words (made-up four-letter words, with a check byte so a typo is caught). Each file is sealed in 1 MiB chunks with AES-256-GCM. The chunk key and nonce prefix come from HKDF-SHA256 over the recovery key and a fresh random 16-byte salt, so every file has its own key although the words never change. A chunk's authenticated data says whether it is the last one, so a cut, reordered or extended file fails to open. The data is padded to a whole MiB. The file name is neutral (`backup-<date>.dat`), and the file has no readable header.
- **What a cloud sees:** that a file exists, its size (to the nearest MiB), its date and its name. It cannot read the contents without the 24 words.
- **The words:** kept on the phone wrapped by the Keystore, and sent once per pairing to the partner as a `bkkey` message (encrypted like all chat traffic) so either of you can show them again. The relay sees only ciphertext. If both phones make a key at once, the older one wins on both.
- **Restore:** pick the file, type the 24 words. The whole file is checked before anything on the phone changes, then the missing messages, files and drawings are added (nothing already on the phone is replaced). The restore needs a paired phone; a new phone pairs first.
- **A new partner phone:** "Partner has a new phone" drops the old session but keeps the chat, files, drawings and pet on that phone, then pairs again with a new code.
- **Automatic backup:** an alarm around 2:30 am starts a job that waits for the charger and writes to the chosen folder, keeping the last 3 files. Reminders (manual mode, or if the automatic save fails): a quiet notice after 2, 5 and 7 days, then every 7 days. Both are local; nothing is sent.

## Moving sticker and GIF previews (0.6.1)

The sticker search grid now also downloads the small animated version of each sticker on screen (up to about 160 KB) from the sticker service, in addition to the still picture. The request is the same kind as before (an image URL on the service's server) and carries no message, name or key. GIF previews reuse the file already downloaded.

## Share to Betweenly and reels (0.7.0)

- **Share button:** Betweenly is a target of Android's Share sheet for text and links (`ShareActivity`, no screen). A shared link or text is sent to the partner exactly like something typed: one encrypted `link` or `chat` message plus a wake ping. Nothing else leaves the phone. The partner can also appear as a direct target in the Share row (a local shortcut, never sent anywhere).
- **Reels:** an Instagram reel/post or TikTok link is recognised from its address on both phones, so there is no new message type. Before sending, the tracking part after `?` (share id, device id) is removed, so the link says nothing about who shared it from which phone.
- **Preview:** the sender's phone builds the card. For TikTok it asks `tiktok.com/oembed` about that one link and downloads the cover picture. For Instagram it fetches the page as a link-preview fetcher (`facebookexternalhit` user agent), because Instagram shows the title and picture only to those. Only the sender's IP address touches Instagram or TikTok. The partner's phone contacts nothing; it receives the title, caption and a small JPEG inside the encrypted message. If the service refuses, the card has no picture.
- **Opening:** tapping a card opens the link; Android hands it to the Instagram or TikTok app if installed.
- **Settings (local only):** "Reels in their own tab" (reels are filtered out of the chat and shown in a Reels tab; the bottom bar then shows icons only) and "Reel notifications" (mutes only reel notices). A reel notice has its own channel and follows the message wording setting.


## Drawing comments, seen and typing notices (0.8.0)

- **Drawing comments:** a comment on the shared page is one small encrypted `dcom` message (`k` = page, `id`, `ts`, `text`) plus a wake ping, like a chat message; clearing a layer sends `dcom` with `op` = `clear` and the page number, no text. A new page removes the old page's comments on each phone by itself. Comments on a saved drawing are private notes kept on this phone only; they are removed when the drawing is deleted. Not included in backups.
- **Notice preferences:** when "Seen notifications" or "Typing notifications" is turned on or off, one encrypted `nprefs` message (`sn`, `tn`: two yes/no values) tells the partner's phone whether to wake this phone for those signals. Nothing is sent while both are off and never were on.
- **Seen notifications (off by default):** with it on, your partner's phone sends the usual seen receipt with an empty wake ping, at most once a minute. This phone shows one notice, at most once a minute, only while the chat is not open.
- **Typing notifications (off by default):** with it on, your partner's phone sends the first "typing" signal of a typing spell with an empty wake ping (at most one every 30 seconds) even if you were not recently active, and this phone shows a quiet "typing" notice for up to 15 seconds while the app is in the background. Both switches cost the other phone a little battery, which the settings text says.
- **Share ranking:** after a share, the app tells Android its partner shortcut was used (a local call), so Android can list Betweenly higher in the Share sheet over time.

## Game chat (0.8.3)

The small chat under X and O and under Dots and Boxes is now kept on this phone for each game (up to 100 lines, sealed with the Keystore key) so it is still there when you come back, and removed when the pair is removed. It is shown only on that game's screen, not in the main chat, and not in backups. Each line is one encrypted `gc` message (`g` = game, `x` = text, up to 200 characters) to the partner, no wake ping. The centred "new game" bubbles are made on each phone by itself; nothing is sent for them.

## Battery refresh (0.8.4)

Tapping the battery card on the Location page sends one encrypted `batreq` message (no content) with an empty wake ping, at most once every 20 seconds. The app also asks by itself when you open that page and every 5 minutes while it is on screen, never in the background. Your partner's phone answers with its usual encrypted battery message, at most once every 30 seconds, and shows no notification.

## Live kiss (0.9.0)

The Touch screen has a Kiss mode. While you hold the heart it sends encrypted `kiss` messages (`on` = true, with an empty wake ping on the first one, then a keep-alive about every 1.5 seconds) and one with `on` = false when you let go. They carry no content. Your partner's phone buzzes for a few seconds on each `on` and stops by itself if the signal stops. The Touch screen refreshes the inbox every second while it is open.

## Phone location switched off

If you share your location and then switch off location for the whole phone, the next encrypted `bat` message carries one extra yes/no field (`loff`), so your partner's screen can say "Phone location is switched off" instead of showing an old place without a reason. It is sent only while sharing is on. The app cannot switch the phone's location back on; it only offers a button to the system setting.

## Live arcade games

Heart Kart, Sky Hop, Snowball Fight, Tiny Tanks and Stack Tower use one WebSocket to the relay (`/play/<room>`) while a two-player game is on screen. It closes when you leave the game or the app goes to the background. Practice against the computer uses no network.

- **What is sent:** about 15 small packets a second with positions and moves in the game, about 0.25 MB a minute measured for Heart Kart (sent and received, one phone).
- **Encryption:** each packet is sealed on the phone (XChaCha20-Poly1305) with a key derived from your session key for that game. Repeated or altered packets are refused.
- **What the relay sees:** a random-looking room id (the same one each time the two of you play that game), when two phones are connected to it, their IP addresses, and packet sizes. It passes packets on and stores none of them.
- **Results:** the result of a finished game is kept like the other games' scores.

### Hangout

The Hangout (a shared 3D house, rooftop and city) uses the same link, with the same encryption and the same view for the relay. Its packets hold your pet's position, pose, kind and the four things it wears, which place you are in and, where the car, motorbike or helicopter is, what you are eating, whether the lights, curtains and door are switched, and whether the little one is with you (not its name). About 0.4 to 0.5 MB a minute, measured on an emulator (sent and received, one phone). Nothing runs once you leave the page. The weather and time of day there are made up by the app; no location is used, and the city is not a real one.

### The little one

Suggesting or agreeing to a name sends one small encrypted `kid` message (the name, up to 16 characters, and the time). The name is kept on both phones with the pet, goes into your own backup, and is deleted with the pet. The relay cannot read it.

### Voice while playing

In the Hangout and in two-player arcade games there is a microphone button. It is off until you tap it, and Android asks for permission the first time.

- **What is sent:** your voice, while the button is on and you speak. Silence is not sent. Measured with both phones talking half the time: about 0.7 MB a minute in total (sent and received, one phone).
- **Encryption:** the same sealed packets on the same live link as the game. The relay passes them on, cannot hear them and stores none. It can see from the number and size of packets that someone is probably talking.
- **Deafen:** the headphone button stops playing what arrives and rests your own microphone. Your partner's phone is told with a tiny sealed packet about once a second, so it can show that you cannot hear.
- **Nothing is recorded.** Sound is played and dropped. The microphone closes when you turn it off, leave, or the app goes to the background.

### Game invites

An invite is a normal encrypted chat message. Tapping Ready sends one small encrypted `inv` message (which game, ready) with an empty wake ping; taking your own invite back sends one without a wake ping. The open invite is kept on the phone, sealed, and disappears after ten minutes.

### Comments and reactions in games

A comment or reaction in a game is one small encrypted message, like a chat message. The relay cannot read it or tell which game it belongs to.

## Pets

The pets are drawn on the phone by the app's own code. Nothing is downloaded. What a pet wears reaches your partner in the encrypted pet message.
