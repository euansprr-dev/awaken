#!/bin/zsh
# Plays a frozen copy of the mod: a git worktree with its own build and game folder at /Volumes/MEDIA/Awaken-play,
# so development builds in this checkout never touch the running game (a rebuild under a running game crashes it).
# Usage: tools/play.sh [commit or branch] [--pack]    (default: build/awaken-v1)
#   --pack  plays the Awakened Pack (docs/plan-pack.html) from its own game folder, run-pack, with every pack profile
#           including new terrain (Tectonic). Worlds in run/ are never opened with it, so they keep vanilla terrain.
#   --together  adds the multiplayer profile (e4mc join links, Simple Voice Chat). Off by default: voice chat opens the
#           microphone, which drops Bluetooth headphones into call quality (mono, low bitrate) for every game sound.
#   --horizon  adds Distant Horizons (the horizon profile). Off by default since 2026-10-25 (Euan): in a new world its
#           far generation kept 4 cores busy and was the lead source of the garbage behind the city's hitches
#           (docs/perf/CITY-FPS.md). AWAKEN's own Far Sight (SPEC §20) draws far terrain by default since Far Sight 2
#           and steps aside while DH is installed; the flag stays one more release. Without it, install takes out a DH
#           jar an earlier install put there.
#   --gradle  starts the game through Gradle's runClient as before 2026-12-06 (the game a child of the Gradle daemon).
#   --no-chill  leaves out the building, decorating and together mods Euan picked on 6 Dec 2026 (the chill profile,
#           SPEC 14.1), which --pack installs since his "add it to my play copy" the same day.
#   --no-variety  leaves out the lands, places, animals and finds Euan picked on 7 Dec 2026 (the variety profile, SPEC
#           14.2), which --pack installs since then. The new lands only appear in worlds made with it. Don't use this
#           flag with a world that was played with them: their blocks and animals would be gone from it.
#   --normal  runs the game at normal priority. By default it runs at high priority (nice -10, Euan 6 Dec: "When I'm
#           playing that's the priority"): only an admin may raise a priority, so sudo asks for the Mac password once as
#           play.sh starts (nothing asked when sudo needs none), and without it the game runs at normal priority.
# Gradle only builds: `playLaunch --no-daemon` writes how runClient starts the game (build/play/launch.zsh) and exits,
# then the game runs with plain java in its game folder, so no Gradle process (about 2 GB, and the game's parent) stays
# in memory while you play (2026-12-06, SPEC §14). Its console goes to logs/play-<time>.log in the play copy; it still
# stops after 43200 s (12 hours) counted from the build, with a thread dump first, as under gradle.sh. When that launch
# can't be used (no launch file, or java stops in its first 10 s with an error), one line says why and the game starts
# through Gradle as before.
set -e
REPO="$(cd "$(dirname "$0")/.." && pwd)"
PLAY=/Volumes/MEDIA/Awaken-play
PACK_MODE=0
ARGS=()
TOGETHER=""
HORIZON=""
VIA_GRADLE=0
CHILL=",chill"
VARIETY=",variety"
HIGH=1
PRIORITY=-10
KEEP=""
for a in "$@"; do
  if [ "$a" = "--pack" ]; then PACK_MODE=1; elif [ "$a" = "--together" ]; then TOGETHER=",together"; elif [ "$a" = "--horizon" ]; then HORIZON=",horizon"; elif [ "$a" = "--gradle" ]; then VIA_GRADLE=1; elif [ "$a" = "--no-chill" ]; then CHILL=""; elif [ "$a" = "--no-variety" ]; then VARIETY=""; elif [ "$a" = "--normal" ]; then HIGH=0; else ARGS+=("$a"); fi
done
# High priority needs an admin: ask once now, before the install and the build, then keep sudo's ticket fresh until the
# game is up (a first build can outlast its five minutes)
if [ $HIGH = 1 ] && ! sudo -n true 2>/dev/null; then
  echo "The game runs at high priority while you play. macOS asks for your Mac password once for that (--normal skips it)."
  sudo -v -p "Mac password: " || { echo "No password given: the game runs at normal priority."; HIGH=0; }
fi
if [ $HIGH = 1 ]; then
  ( while kill -0 $$ 2>/dev/null; do sudo -n -v 2>/dev/null; sleep 60; done ) &
  KEEP=$!
fi
REF=${ARGS[1]:-build/awaken-v1}
if [ ! -e "$PLAY/.git" ]; then
  git -C "$REPO" worktree add --detach "$PLAY" "$REF"
else
  if [ -n "$(git -C "$PLAY" status --porcelain --untracked-files=no)" ]; then
    echo "The play copy has local changes; not touching it." >&2
    exit 1
  fi
  git -C "$PLAY" checkout --quiet --detach "$REF"
fi
# the first time, bring over your worlds and settings from the development game folder
mkdir -p "$PLAY/run"
if [ ! -d "$PLAY/run/saves" ] && [ -d "$REPO/run/saves" ]; then cp -R "$REPO/run/saves" "$PLAY/run/saves"; fi
if [ ! -f "$PLAY/run/options.txt" ] && [ -f "$REPO/run/options.txt" ]; then cp "$REPO/run/options.txt" "$PLAY/run/options.txt"; fi
if [ $PACK_MODE = 1 ]; then
  mkdir -p "$PLAY/run-pack"
  if [ ! -f "$PLAY/run-pack/options.txt" ] && [ -f "$PLAY/run/options.txt" ]; then cp "$PLAY/run/options.txt" "$PLAY/run-pack/options.txt"; fi
  python3 -I "$PLAY/tools/pack.py" install "$PLAY/run-pack" perf${HORIZON},feel,sound,comfort${TOGETHER}${CHILL}${VARIETY},world
  echo "Playing the Awakened Pack: $(git -C "$PLAY" log --oneline -1) (game folder run-pack)"
  GAME_ARGS=(-PgameDir=run-pack)
  # 7 Dec: without the variety mods the game already holds 4.0 to 4.6 GB after a full collection, so with their blocks and
  # models the collector would sit at its 5 GB aim and never stop
  [ -z "$VARIETY" ] || GAME_ARGS+=(-PsoftMax=6G)
else
  echo "Playing $(git -C "$PLAY" log --oneline -1)"
  GAME_ARGS=()
fi
CEILING=43200
# the way before 2026-12-06, and the fallback: Gradle builds and runs the game as its child, under gradle.sh's watchdog
through_gradle() {
  [ -n "$KEEP" ] && kill $KEEP 2>/dev/null
  exec "$PLAY/tools/gradle.sh" $CEILING runClient "${GAME_ARGS[@]}"
}
[ $VIA_GRADLE = 0 ] || through_gradle
if ! grep -q "register('playLaunch')" "$PLAY/build.gradle"; then
  echo "Starting the game through Gradle: this commit is older than the launch without Gradle."
  through_gradle
fi

# Build, and write how runClient would start the game. The Gradle process exits when the build is done.
LAUNCH="$PLAY/build/play/launch.zsh"
rm -f "$LAUNCH"
STARTED=$SECONDS
BUILT="$("$PLAY/tools/gradle.sh" $CEILING playLaunch --no-daemon "${GAME_ARGS[@]}")" || true
BUILD_LOG="$(print -r -- "$BUILT" | sed -n 's/^log: //p' | head -n 1)"
WHY=""
if ! print -r -- "$BUILT" | grep -q '^EXIT 0$'; then
  WHY="the build stopped with an error${BUILD_LOG:+ (log: $PLAY/$BUILD_LOG)}"
elif [ ! -s "$LAUNCH" ]; then
  WHY="the build wrote no launch file"
elif ! zsh -f -n "$LAUNCH" 2>/dev/null || ! source "$LAUNCH" || [ "$PLAY_LAUNCH_COMPLETE" != 1 ] || [ ! -x "$PLAY_JAVA" ]; then
  WHY="the launch file the build wrote can't be used ($LAUNCH)"
fi
if [ -n "$WHY" ]; then
  echo "Starting the game through Gradle instead: $WHY."
  through_gradle
fi

# From here on the script only watches the game: nothing in it may stop the watch.
set +e
# zsh runs a background job at nice +5 by default (BG_NICE): the game ran at that on 6 Dec, so macOS kept it on the
# efficiency cores and Euan's frames fell even on Lite. The game runs at the priority you started play.sh with.
setopt NO_BG_NICE
mkdir -p "$PLAY/logs" "$PLAY_DIR"
LOG="$PLAY/logs/play-$(date +%Y%m%d-%H%M%S).log"
echo "Starting the game without Gradle (console: $LOG)"
(
  cd "$PLAY_DIR" || exit 1
  # the environment it had as Gradle's child: gradle.sh's two variables, then the run's own
  export JAVA_HOME="${PLAY_JAVA:h:h}" GRADLE_USER_HOME=/Volumes/MEDIA/.gradle-home
  for kv in "${PLAY_ENV[@]}"; do export "$kv"; done
  exec "$PLAY_JAVA" "${PLAY_JVM[@]}" -cp "$PLAY_CP" "$PLAY_MAIN" "${PLAY_ARGS[@]}"
) >> "$LOG" 2>&1 & # appended, so the watchdog's lines below never land under the game's
GAME=$!
# high priority (--normal: as started); the game's threads all start after this, so they all take it
if [ $HIGH = 1 ]; then
  if sudo -n renice -n $PRIORITY -p $GAME >/dev/null 2>&1; then echo "The game runs at high priority (nice $PRIORITY)."
  else echo "Couldn't raise the game's priority (sudo's ticket ran out): it runs at normal priority."; fi
fi
[ -n "$KEEP" ] && kill $KEEP 2>/dev/null
OPENED=$SECONDS
# a launch that can't start (a bad argument, a missing class) stops within seconds: then Gradle starts the game instead
while kill -0 $GAME 2>/dev/null && [ $((SECONDS - OPENED)) -lt 10 ]; do sleep 0.5; done
CODE=""
if ! kill -0 $GAME 2>/dev/null; then
  CODE=0; wait $GAME || CODE=$?
  if [ $CODE != 0 ]; then
    echo "Starting the game through Gradle instead: java stopped $((SECONDS - OPENED)) s after it started, with exit code $CODE (console: $LOG)."
    through_gradle
  fi
fi
# the ceiling counts from the build, as it did when Gradle built and ran the game in one go
while [ -z "$CODE" ] && kill -0 $GAME 2>/dev/null; do
  if [ $((SECONDS - STARTED)) -ge $CEILING ]; then
    # as gradle.sh does: the game's threads into the log, a minute at most, then stop it
    {
      echo "==== WATCHDOG thread dump of $GAME $PLAY_MAIN"
      "${PLAY_JAVA:h}/jstack" -l $GAME < /dev/null &
      JP=$!; W=0
      while kill -0 $JP 2>/dev/null && [ $W -lt 60 ]; do sleep 1; W=$((W + 1)); done
      kill $JP 2>/dev/null
      echo "WATCHDOG: killed after ${CEILING}s"
    } >> "$LOG" 2>&1
    kill $GAME 2>/dev/null
    W=0
    while kill -0 $GAME 2>/dev/null && [ $W -lt 30 ]; do sleep 1; W=$((W + 1)); done
    kill -0 $GAME 2>/dev/null && kill -9 $GAME
    break
  fi
  sleep 5
done
if [ -z "$CODE" ]; then CODE=0; wait $GAME 2>/dev/null || CODE=$?; fi
echo "EXIT $CODE" >> "$LOG"
echo "log: $LOG"
tail -n 40 "$LOG"
true
