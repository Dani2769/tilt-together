# TiltTogether

## Solo and co-op

Continue Solo and the level cards launch the existing single-player game.
Co-op currently has one course, **Neon Relay** (150 seconds). The host controls
left/right and the guest controls up/down. Both phones show the host's ball,
timer, health and collision count. Fixed walls block movement and count hits;
they do not remove hearts. Three separate wall hits within two seconds slow the
ball to 38% speed for 1.5 seconds and turn it purple, matching the solo slowdown.
Two moving patrols and a red hazard zone cost one shared heart and respawn the
ball at the start or the activated midpoint checkpoint. A one-second damage
cooldown prevents multiple hearts being removed by one contact. Both collected
keys remain saved after respawn; the goal stays locked until both are collected.
Losing all three hearts or running out of time ends the round.

### Test with two devices

1. Install the same current build on both devices. This version uses lobby
   protocol 3; older builds cannot join it.
2. Connect both phones to the same Wi-Fi. For an emulator plus a physical phone,
   host on the phone, join on the emulator, and put the computer on the same LAN.
3. Choose Host Game, create a room, and enter its IP, port and six-digit code on
   the guest's Join Game screen. Allow local-network permission if requested.
4. Both press Ready; the host presses Start Game.
5. Hold both phones in landscape and calibrate each while keeping still.
   Only after both calibrations succeed does the three-second countdown start.
6. Verify that host tilt only moves horizontally and guest tilt only moves
   vertically. Collect the first key in the lower-left area, pass below the first
   wall, activate the middle checkpoint, and pass above the second wall to the
   second key. Avoid the red zone on the way to the goal.
7. Pause/recalibrate, rotate one phone, or background either app. Movement and
   the timer should stop; both recalibrate to resume with the same progress.
8. Reach the goal or let time expire. Both should see the same result. The host
   returns to the room, where both can Ready again for a fresh round.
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
and calibration screen. During play, either player can press **Pause / Sensitivity**:
the host freezes the shared round and clears both calibrations. Changing sensitivity
also invalidates both calibrations (including a partner who already finished).
Each choice is saved to that device's settings and affects only that player's axis.
Both players must calibrate again before the three-second countdown resumes play.
The guest waits for the host to acknowledge a calibration reset before calibrating.

### Automated verification

Run `gradlew.bat testDebugUnitTest assembleDebug` with Android Studio's JBR as
`JAVA_HOME`. Tests cover readiness and handshake validation, a two-client round,
calibration/countdown gating, movement and walls, a route to the goal, timeout,
diagonal speed, pause tokens, stale input, disconnection, patrol sweep collisions,
health loss, checkpoint respawn, persistent keys, slowdown and mechanic snapshots.
The upgraded course is tested with a safe route at multiple patrol phases. Physical sensor feel
and real Wi-Fi latency still require the device test above.
