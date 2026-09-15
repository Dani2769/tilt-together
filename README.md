# TiltTogether

## Solo and co-op

Continue Solo and the level cards launch the existing single-player game.
Co-op has three selectable courses. The host controls
left/right and the guest controls up/down. Both phones show the host's ball,
timer, health and collision count. Fixed walls block movement and count hits;
they do not remove hearts. Three separate wall hits within two seconds slow the
ball to 38% speed for 1.5 seconds and turn it purple, matching the solo slowdown.
Two moving patrols and a red hazard zone cost one shared heart and respawn the
ball at the start or the activated midpoint checkpoint. A one-second damage
cooldown prevents multiple hearts being removed by one contact. Both collected
keys remain saved after respawn; the goal stays locked until both are collected.
Losing all three hearts or running out of time ends the round.

| Course | Difficulty | Time | Objectives |
| --- | --- | --- | --- |
| Warm-up | Easy | 90s | Fixed walls, shared steering, reach the goal |
| Relay | Medium | 150s | Two keys, midpoint checkpoint, moving patrols |
| Neon Challenge | Hard | 100s | Keys, checkpoint, faster patrols and two hazard zones |

The host selects a course in the connection room. Both players see its name,
difficulty and objectives. Changing course clears both Ready states; readiness
messages are tied to the current room selection revision so delayed messages do
not ready a player for a different selection. All courses are available directly.

After victory the host can choose Next Level, Retry or Back to Room. After defeat,
Retry and Back to Room are available. Completing the final course offers Play from
Level 1. Every new round resets health, time, hits, keys, checkpoint, effects and
event IDs, requires both calibrations, and then counts down. A separate round ID
recreates local calibration/feedback state on both phones, including on retries.
Course selection and progression belong to the current room; no co-op unlocks or
scores are persisted to solo progress.

### Test with two devices

1. Install the same current build on both devices. This version uses lobby
   protocol 7; older builds cannot join it.
   Relay replaces its lower patrol with a gold pressure switch and gate. Keep
   the entire ball on the switch for two seconds to permanently open the gate
   toward the second key. Leaving early, pausing, or respawning resets an
   unfinished hold. The host shares hold progress and gate state with the guest.
   Short tilt-update gaps freeze the countdown/simulation instead of forcing
   recalibration. After three seconds without updates, both players pause and
   see which player's input stopped. Background/rotation pauses remain immediate.
2. Connect both phones to the same Wi-Fi. For an emulator plus a physical phone,
   host on the phone, join on the emulator, and put the computer on the same LAN.
3. Choose Host Game, create a room, and enter its IP, port and six-digit code on
   the guest's Join Game screen. Allow local-network permission if requested.
4. The host selects a level. Verify both see the same course and that changing
   it clears readiness. Both press Ready; the host presses Start Game.
5. Hold both phones in landscape and calibrate each while keeping still.
   Only after both calibrations succeed does the three-second countdown start.
6. Verify that host tilt only moves horizontally and guest tilt only moves
   vertically. Collect the first key in the lower-left area, pass below the first
   wall, activate the middle checkpoint, and pass above the second wall to the
   second key. Avoid the red zone on the way to the goal.
7. Pause/recalibrate, rotate one phone, or background either app. Movement and
   the timer should stop; both recalibrate to resume with the same progress.
8. Reach the goal or let time expire. Both should see the same result. Check
   Next Level, Retry, Back to Room, and Play from Level 1 after the final course.
   Both phones must show fresh calibration and a reset round after each transition.
9. Disconnect a player during play. The round must end and the host must be able
   to accept a replacement guest. Solo progress is separate from co-op results.
10. Check that a patrol can hit a stationary ball, damage sends both screens to
    the same checkpoint, and keys stay collected. Trigger three rapid wall hits
    to verify the shared purple slowdown effect. Pause during these effects:
    patrol movement and effect timers should freeze until play resumes.

The host simulates the round and sends snapshots approximately 30 times/second.
Both screens use a 2:1 inner board to keep movement and collision geometry equal
across phone sizes. Stale control input pauses the round after one second.
Each calibration cycle has a new token so delayed input cannot affect a resumed round.

Each player can choose Low, Medium or High sensitivity in the connection room
and calibration screen. During play, either player can press **Pause / Settings**:
the host freezes the shared round and clears both calibrations. Changing sensitivity
also invalidates both calibrations (including a partner who already finished).
Each choice is saved to that device's settings and affects only that player's axis.
Both players must calibrate again before the three-second countdown resumes play.
The guest waits for the host to acknowledge a calibration reset before calibrating.

Co-op feedback uses the existing bundled victory, defeat and goal-unlock sounds,
with preloaded short effects for keys, checkpoint, collisions, damage, slowdown,
countdown beats and Go. The host assigns each event a monotonically increasing
ID and retains the latest 16 in snapshots. Each phone consumes IDs once, including
when muted or backgrounded, and discards events from previous calibration cycles.
This avoids replaying sounds on repeated updates and retains events across skipped
UI frames. It is a bounded recent-event log, not a replay of an entire round.

Each phone's pause screen has SFX/music switches, separate volume sliders, an SFX
preview and vibration toggle. Preferences are saved locally; they do not change
the partner's settings. Music pauses when the round pauses or the app backgrounds,
and resumes when play resumes. Device/system vibration settings still apply.
Feedback is triggered when the host event is received, so guest latency includes
network delivery and the phone's audio hardware latency; real devices must be tested.

### Automated verification

Run `gradlew.bat testDebugUnitTest assembleDebug` with Android Studio's JBR as
`JAVA_HOME`. Tests cover readiness and handshake validation, a two-client round,
calibration/countdown gating, movement and walls, a route to the goal, timeout,
diagonal speed, pause tokens, stale input, disconnection, patrol sweep collisions,
health loss, checkpoint respawn, persistent keys, slowdown and mechanic snapshots.
The upgraded course is tested with a safe route at multiple patrol phases. Physical sensor feel
and real Wi-Fi latency still require the device test above.
