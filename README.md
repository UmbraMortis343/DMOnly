# The Resistance

*Talk to your friends without being farmed.*

An Android app for Instagram DMs and Messenger without the feeds. Social apps are built to keep you scrolling;
this one keeps the useful part (your conversations) and refuses the rest.
Open source. **Not affiliated with, endorsed by, or connected to Meta, Instagram or Facebook.**
It shows the normal instagram.com and facebook.com websites and hides the parts that are built to keep you scrolling.

## What it does

| Tab | What you get |
|---|---|
| **DMs** | Instagram direct messages. Posts and reels friends send you open, but swiping to the next reel sends you back. |
| **Stories** | **Search**, **Profile**, **+ Post** and **+ Story** buttons, story circles, then posts from people you follow (newest first). Search people, open profiles (including your own) and their posts, follow. No suggested posts, Explore grid or Reels feed. |
| **Messenger** | Facebook Messenger chats (via facebook.com/messages). |
| **Settings** | Turn tabs on/off, the notifications add-on, take a timed **feed break** (5–60 min of normal Instagram), check for updates. |

**+ Post / + Story** ask where to make it: **Here** (the website: a photo or video) or the **Instagram app**
(music, stickers, filters). For the app, you pick a photo or video and it's handed to Instagram, which asks
whether it's for your Story or Feed.

Links to other websites open in your normal browser. Instagram tabs stay in portrait.

## Install (Android 8+)

1. On your phone, open **[Releases](../../releases/latest)** and tap **TheResistance.apk**.
2. Allow your browser to install apps when asked, then tap **Install**.
3. Turn that permission back off afterwards: *Settings → Apps → Special app access → Install unknown apps → your browser → Off*.
4. Open Resistance and log in to Instagram and Facebook as normal.

## Updates

The app checks for a new version about twice a day (or tap **Settings → Check for updates**).
When there is one, tap **Download**, open the file, and install. Updates install over the old version and you stay logged in.
Every version and what changed is listed on the [Releases](../../releases) page.

## Privacy & security

- Your logins go straight to Instagram/Facebook over HTTPS. There is no other server, analytics or tracking.
- The app never reads what you type or your messages. Its only page script hides buttons and tells the app which page you're on.
- Logins are stored in the app's private storage (no backups), and the APK is a signed, non-debuggable release build.
- The signing key is kept in encrypted GitHub secrets, not in this repository.

## Notifications (optional add-on)

Websites can't receive notifications, so notifications come from a separate small app,
**Resistance Notifications** (`ResistanceNotifications.apk` on the [Releases](../../releases/latest) page, or
*Settings → Notifications → Download the add-on* in The Resistance). Keeping it separate means The Resistance
itself never needs notification access.

Keep the official Instagram and Messenger apps installed with notifications on (you can remove them from your
home screen). Open Resistance Notifications, turn it on and allow notification access. Their notifications are
then re-shown (sender, message, picture, and the Reply/Like buttons, which also work on a smartwatch), the
originals are removed, and tapping one opens The Resistance instead of the official app.

It only reads Instagram and Messenger notifications (plus Discord, for the optional feature below) and goes online only for that optional feature. If Android calls it a
"restricted setting": *Settings → Apps → Resistance Notifications → ⋮ → Allow restricted settings*.
Google Play Protect may warn about it because it reads notifications; that's expected for this kind of app.

**If notifications stop:** open Resistance Notifications. It shows what's wrong and a button to fix it,
for example when the phone has put it to sleep (Samsung does this to apps you don't open) or Android has
taken away its permission to show notifications. If it can't show its own notification, it leaves the
official one alone, so you never miss a message.

## Send messages to your own assistant (optional, add-on)

Off by default. In **Resistance Notifications → Send messages to my assistant** you can have the add-on
read the official **Instagram, Messenger and Discord** apps' message notifications and send each message
(app, sender, chat, Discord server/channel, text, time) to **your own server**, which keeps them for 48 hours
so an AI assistant can tell you who messaged and what they said.

- Read-only: it can't send messages, and your own replies aren't included.
- It contacts only the server address you type in, using an add-only key you save in the add-on (kept in
  its private storage, never shown again). It reads every message in a grouped notification and skips
  repeats. If you're offline, messages wait on the phone (up to 48 hours).
- The server needs a `POST /ingest/messages` endpoint (JSON `{"messages":[{id, app, sender, chat, place,
  text, time}]}`, `Authorization: Bearer <key>`, `id` is a fingerprint to ignore repeats) and
  `GET /ingest/ping` to check the key.

## Building it yourself

Pushing to `main` builds both apps (`app/` and `notifs/`) and publishes a release with GitHub Actions. To build in your own copy, add two repository
secrets: `DMONLY_KEYSTORE_B64` (a PKCS12 keystore with key alias `dmonly`, base64-encoded) and
`DMONLY_KEYSTORE_PASSWORD`. Without them the workflow skips the build.

The blocking rules live in `evaluate()` and `injectHelpers()` in `MainActivity.java`.
Instagram and Facebook change their sites often, so things may need adjusting.
