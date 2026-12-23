# Backlog

## Risky unknowns
| Unknown | State |
|---|---|
| Lost, late, duplicated, reordered packets | simulated (`core` tests) |
| Replay or wrong-code phones | simulated |
| Discovery and talk over real UDP sockets, between two isolated hosts | tested (Linux network namespaces: clean, broadcast blocked, 10% loss, wrong code) |
| Screen-off reception under Doze on this kid's phone brand | **needs real device** |
| Router blocks phone-to-phone traffic (guest Wi-Fi, "AP isolation") | **needs real device** |
| Real mic level, speaker loudness, end-to-end delay | **needs real device** |

## v1 real-device checklist
0. Media volume up on both phones (settings: hold the gear 2 s).
1. Install on both phones, make a code on one, tap it into the other. Both show the other's animal within 5 s.
2. Hold TALK, say a sentence. It plays on the other phone, start and end not clipped.
3. Lock the listening phone, wait 10 minutes, talk. It still plays.
4. Turn Wi-Fi off and on. They reconnect with no taps.
5. Press TALK on both at once. One wins, nothing hangs.

If step 2 loses the first syllable, tune `CHIRP_LATENCY_FRAMES` in `WalkieService`.

## Later (not in v1)
- Works over a phone hotspot (car, camping). Done = two phones talk with one hosting the hotspot.
- Leave a message when the other phone is off. Done = it plays when that phone comes back.
- Stable signing key. The APK is signed with the building machine's debug key, so a build from another machine needs an uninstall and a new pairing. Done = an update installs over v1.
