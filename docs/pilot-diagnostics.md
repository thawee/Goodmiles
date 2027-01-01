# Local pilot diagnostics

With a Bluetooth or Wi-Fi adapter selected, Connection → Details → **Save report** saves a text file directly to Downloads on Android 10+, without a picker or a new permission. It contains connection counters, setup/recovery durations, current Java heap use/limit, the first activity draw measurement, and recent crash categories and relative ages. It excludes adapter identity/address, raw replies, exception messages/traces, location, vehicle names and absolute crash timestamps. Nothing is uploaded automatically.

- **First draw:** elapsed milliseconds from the start of activity creation to its first `OnDraw` callback. Recorded automatically once per process. Unavailable until an activity draws. This excludes background time before the activity opens. Use the external cold launch test to include process startup.
- **Reconnect:** successful connections after the initial success, for the current adapter/car session. Recovery duration starts when an established connection fails and ends after a new session is ready; includes retry backoff, failed retries, setup and ignition wait. Initial connection failures do not count as reconnects. Deliberate source/car changes start a new session.
- **Memory:** current Java heap used and maximum, in KiB. This does not measure native, graphics or whole-device memory. Snapshot reads call `Runtime` and read cached history; they do not query Android services or access storage.
- **Crash history:** latest 32 known events in the previous seven days. A delegating uncaught exception handler saves fixed Java-crash markers locally before Android terminates the process. On Android 11+, a one-time background query also includes Android's available app crash/native-crash/ANR exit history, merging matching Java events. Android 10 has local Java history only. Android can trim historical exits; counts represent recorded history, not a guarantee that every crash was captured. A null count means loading/unavailable, never zero.

The existing Cabin read-only `content://apincer.android.dashboard.telemetry/v1/snapshot` interface preserves columns 0–23 and appends these optional numeric columns. Existing caller restrictions are unchanged.

| Index | Column | Value |
| --- | --- | --- |
| 24 | `pilot_first_draw_ms` | Milliseconds from activity creation; nullable until drawn |
| 25 | `pilot_heap_used_kb` | Current Java heap used, KiB |
| 26 | `pilot_heap_limit_kb` | Java heap maximum, KiB |
| 27 | `pilot_crash_count_7d` | Known seven-day crash/ANR count, capped at 32; nullable while loading/unavailable |
| 28 | `pilot_obd_reconnects` | Completed reconnects in the current real OBD session; nullable without one |
| 29 | `pilot_obd_last_reconnect_ms` | Most recent full recovery duration; nullable before recovery |

Readers must find columns by name, tolerate older providers missing them and tolerate null values. They need not request a larger projection. These fields contain no identifiers or raw failure details.

Unit tests cover crash retention/serialization, relative-age export, reconnect/backoff accounting and existing report privacy. The APK and lint checks validate Android integration. First draw delivery, OEM crash-history availability, Downloads behavior and real adapter ignition recovery still require validation on the target head unit; desktop unit tests cannot prove those behaviors.
