#!/bin/sh
# Copies the service records and settings from the old app ID to the new one over adb.
# Both must be debug builds, since run-as only works for them. Run before opening the new app.
set -eu
OLD=com.h1.dashboard
NEW=apincer.android.dashboard
ADB=${ADB:-adb}
TMP=$(mktemp -d)
trap 'rm -rf "$TMP"' EXIT

"$ADB" shell am force-stop $OLD
"$ADB" shell am force-stop $NEW
"$ADB" shell run-as $NEW mkdir -p databases shared_prefs
for f in databases/service.db databases/service.db-wal databases/service.db-shm shared_prefs/dashboard.xml; do
    if "$ADB" shell run-as $OLD ls $f >/dev/null 2>&1; then
        "$ADB" exec-out run-as $OLD cat $f > "$TMP/file"
        "$ADB" shell "run-as $NEW sh -c 'cat > $f'" < "$TMP/file"
        echo "copied $f ($(wc -c < "$TMP/file" | tr -d ' ') bytes)"
    else
        "$ADB" shell run-as $NEW rm -f $f
    fi
done
echo "Open the new app and check Maintenance before uninstalling $OLD."
