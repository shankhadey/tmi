# Roger: a two-phone walkie talkie for a kid

## Brief (confirmed 2026-12-23)
- **Who / job:** a kid with an old Android phone, and a parent. Hold a big button, talk, the other phone plays it within half a second.
- **Where:** two Android phones (8.0+) on the same home Wi-Fi. No server, account, internet or analytics.
- **Distribution:** family only, sideloaded APK.
- **Non-negotiables:** usable without reading; only phones sharing the secret picture code can talk or listen; nothing household-specific hardcoded; no runtime dependencies beyond the Kotlin stdlib.
- **Done for v1:** a stranger installs it on two phones, enters the picture code, and holds a conversation first try, including when the listening phone's screen is off.

## Layout
- `core/`: pure JVM, no Android. Protocol, crypto, jitter buffer, voice effects, sounds. All tested on a simulated bad network.
- `app/`: Android shell. `WalkieService` (foreground, owns radio, sockets, audio) and `MainActivity` (views only).

## Protocol (v1, UDP port 47474)
Envelope: `"RG" 0x01` (GCM AAD) + 12 byte random nonce + AES-128-GCM(plaintext), tag 16 bytes.
Plaintext, big endian: `type u8, fromId i64, fromSession i64, toSession i64, counter i64, body`.

| type | body | |
|---|---|---|
| 1 HELLO | avatar u8 | discovery and keepalive |
| 2 VOICE | talkId i32, seq i32, 320 x i16 | |
| 3 END | talkId i32, frameCount i32 | sent 3 times |
| 4 SOUND | soundId u8, eventId i32 | sent 3 times, deduped by eventId |
| 5 BYE | empty | radio turned off |

- **Key:** PBKDF2-HMAC-SHA256 over the picture code, 210,000 iterations, fixed app salt. 6 pictures from 12 gives about 3 million codes; stretching makes offline guessing cost days. Good for a home network, not for state secrets.
- **Session:** random non-zero i64 per Radio instance. A packet is accepted only if `toSession` is mine and `counter` is new for that sender session (64-wide sliding window). So recordings of old traffic cannot be replayed.
- **Handshake:** a HELLO with `toSession = 0` (broadcast) never changes state; it only triggers a unicast HELLO reply addressed to the sender's session. A HELLO addressed to my session proves freshness: add or update that peer (session, address, avatar), and if it was new or its session changed, reply once with a HELLO addressed to it. Ignore packets from my own id.
- **Timing:** broadcast HELLO on start and every 2 s with no peer, every 5 s otherwise. Unicast HELLO to each peer every 2 s. Any accepted packet refreshes the peer; drop it after 10 s of silence.
- **Half duplex:** starting while receiving returns BUSY. If two phones start at once, the lower device id wins: the other gets `onTalkCut` and hears the winner; the winner ignores the loser's talkId. A third talker is ignored while one is playing.
- **Limits:** a talk is cut after 60 s.
- **Jitter buffer:** start playing at 8 frames (160 ms) or on END. Missing frame: repeat the last at half volume once, then silence. Late or duplicate frames dropped. More than 50 queued: skip ahead to 10. Finished when END is reached and drained, or after 600 ms without a packet.

## Commands
`gradle :core:test`, `gradle :app:testDebugUnitTest` (writes screenshots to `app/build/screens/`), `gradle :app:assembleDebug`
