# TVMonitoring Android TV Agent · BE05

BE05 adds the Agent side of device pairing and synchronization. The Agent uses the existing
Backend URL policy and `POST /api/v1/devices/pair`, `GET /api/v1/devices/me` and
`POST /api/v1/devices/me/sync` contracts. Parent PIN authorization is provided by the existing
screen gate. The PIN stays local. The Agent never receives a Parent JWT.

## Credential and pairing boundary

After a successful pair and verification, the Device Token is encrypted with a dedicated
AES-256-GCM key in Android Keystore and stored atomically below `noBackupFilesDir`. The
authenticated association contains the normalized Backend URL, Agent ID, Backend device ID and
pairing generation. A new generation is created for every successful association. Usage rows are
baselined before the first upload, so pre-pairing and previous-owner history is not disclosed.
Room v3 introduced baseline capture in the pairing transaction. A monitoring session keeps its original
generation. Late commits from a previous session advance the baseline in the same transaction
as the usage checkpoint. Start a new monitoring session after pairing to upload same-day usage.
Local daily limits still include the full local day. Cached remote policies remain active offline
and on revocation. Explicit local removal clears the credentials and remote policies. To revoke
the token or recover a lost pairing response, use the Parent API to list devices and unpair the
old device before generating a new code. Local removal alone cannot revoke a server token.

## INT01 · Room v5

Unpaired TVs edit LOCAL rules. Paired TVs cache the server snapshot (REMOTE) and stage
one immutable mutation per package (PENDING). The TV applies the draft offline, including
a confirmed delete. Wait for acknowledgment or resolve a conflict before editing that
package again. Reopening the app retries with the same UUID and pairing generation.
Unlink discards the association's drafts and cache. A pending rule has no confirmed
Backend version and cannot produce Backend violation evidence.

Migration imports the stricter V4 rule before first sync. Remote-only cache is never
uploaded. V3 BOTH rules of unknown origin require parent review. On conflict the TV
retains the proposed action and enforces the more restrictive enabled rule. In the
PIN-protected Policies screen choose Confirm TV version to submit a fresh mutation
against the displayed server state, or Use server version to discard the draft.

## Synchronization lifecycle

Pairing triggers verification and an initial sync. While the Activity is alive the
coordinator checks policies every 45 seconds, including when monitoring is stopped.
Automatic usage upload still requires monitoring. Creating a policy needs current
inventory. The coordinator serializes requests, batches at most
500 usage rows, and retries temporary failures with bounded exponential backoff and jitter. HTTP
401 stops authenticated retries until the parent performs recovery. 429 honors numeric `Retry-After` when
available. The UI exposes pairing, verification, sync, policy revision and pending violation
status without displaying credentials.

## Manual Android TV verification

Build the debug APK, install it on an API 28 or API 36 Android TV Emulator, unlock the parent gate,
save the Backend URL, test Health, generate a six-digit Parent pairing code, and use **Pair Device**
on **Backend Connection**. Verify the Device ID, run **Sync Now**, then stop the Backend or network
and confirm local monitoring, usage statistics and cached policies continue to work. Restore the
Backend and confirm a later sync does not duplicate cumulative usage or policy violations.

`BackendCoordinatorTest` normally uses MockWebServer. For integration with an isolated test
server on host port 18085, supply two fresh one-time codes as instrumentation arguments
`be05First` and `be05Second`. On the host, create an Always Restricted policy for an eligible
application after the first inventory arrives and unpair once the first violation arrives.
This test uses real TV metadata and inventory, an isolated test identity, controlled usage
and violation fixtures, and a simulated offline state. Overlay enforcement needs a separate
manual test with Usage Access and Accessibility enabled.

For a real Usage Access check, use a disposable TV emulator with Usage Access already granted
and pass the additional instrumentation argument `be05Observe=true` alongside the two codes.
Keep the target app closed until the host creates the policy. Allow the TV to fetch that policy,
then open the target package and leave it in the foreground for at least two polling cycles plus
the five-second overlap. The test restricts Usage Events to the selected package and test window.
It waits for a committed launch, positive foreground time and a locally detected violation while
the coordinator simulates offline mode. The host should unpair only after the violation arrives.
Check the old and new device IDs in the isolated MySQL schema. The new ID should have current
inventory and no previous usage, policies or violations. Never use production pairing codes.

Instrumentation stops the target process. After the suite, check the service under both enabled
and bound services in `adb shell dumpsys accessibility`. An enabled service may still be disconnected.
