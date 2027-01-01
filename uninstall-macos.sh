#!/bin/bash
# Removes the NzbCast app from a Mac:
#   ./uninstall-macos.sh
# Settings (with the keys and passwords), watch progress and My List stay unless --purge is given:
#   ./uninstall-macos.sh --purge
set -euo pipefail

# The same as appName in desktop/build.gradle.kts.
PROCESS=NzbCast
APP=$PROCESS.app
# The same as AGENT_LABEL in LaunchAgent.kt.
AGENT_LABEL=nzbcast.desktop
# Longer than SHUTDOWN_WAIT_SECONDS in the server's Main.kt.
QUIT_SECONDS=10
# The same as SERVER_PORT in the server's Main.kt.
SERVER_PORT=8700

main() {
    [ "$(uname)" = Darwin ] || fail "This is for a Mac. On Linux, use uninstall.sh."
    [ "$(id -u)" -ne 0 ] || fail "Run without sudo, as the person who uses the app."
    local purge=false
    case "${1:-}" in
        "") ;;
        --purge) purge=true ;;
        *) echo "Usage: $0 [--purge]" >&2; exit 2 ;;
    esac

    step "Quitting the app"
    quit_app

    local settings=$HOME/.config/nzbcast library=$HOME/.local/share/nzbcast
    if $purge; then
        step "Removing settings and library"
        refuse_while_server_runs
        refuse_if_library_moved "$settings/server.env"
        rm -rf "$settings" "$library"
        echo "Removed settings, watch progress and My List."
    else
        echo "Keeping settings in $settings, and the library in $library"
        echo "(--purge removes them too)."
    fi

    # The app goes last: if macOS does not allow deleting it, everything else is done.
    step "Removing the app"
    rm -f "$HOME/Library/LaunchAgents/$AGENT_LABEL.plist"
    rm -rf "$HOME/Applications/$APP" "/Applications/$APP"

    step "Done"
}

# Quits every copy this user is running, including one opened from the disk image.
quit_app() {
    pkill -x -U "$(id -u)" "$PROCESS" || return 0

    for _ in $(seq "$QUIT_SECONDS"); do
        pgrep -x -U "$(id -u)" "$PROCESS" >/dev/null || return 0
        sleep 1
    done

    fail "NzbCast is still running. Quit it from the menu bar, then run this again."
}

# The command-line server keeps its files in the same folders as the app, and would lose them while it runs.
refuse_while_server_runs() {
    lsof -nP -iTCP:"$SERVER_PORT" -sTCP:LISTEN >/dev/null || return 0

    fail "Something still uses port $SERVER_PORT, perhaps the command-line server, which shares these files." \
        "Nothing was removed. Stop it, then run this again."
}

# server.env can name another data folder, and deleting server.env would leave that folder behind unmentioned.
refuse_if_library_moved() {
    local folder_setting='^[[:space:]]*(NZBCAST_DATA_DIR|XDG_DATA_HOME)[[:space:]]*=.*[^[:space:]]'
    local moved
    moved=$(grep -E "$folder_setting" "$1" 2>/dev/null) || return 0

    fail "$1 keeps the library in another folder:" \
        "$moved" \
        "Nothing was removed. Delete that folder and this line yourself, then run this again."
}

# Prints each argument on a line of its own, then stops.
fail() {
    printf '%s\n' "$@" >&2
    exit 1
}

step() { printf '\n== %s\n' "$1"; }

main "$@"
