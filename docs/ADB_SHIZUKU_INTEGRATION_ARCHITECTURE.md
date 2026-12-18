# SA4C-TERMINAL ADB and Shizuku Integration Architecture

Status: Architecture specification; no ADB transport or Shizuku client is implemented by this document.

## Purpose

Define a native-first, user-authorized integration path for optional Android debugging capabilities without weakening the app sandbox or misreporting privilege.

## Execution contexts

| Context | Authority | Availability contract |
|---|---|---|
| Standard | SA4C app UID and Android app sandbox | Always available |
| Shizuku | Binder-mediated access to the Shizuku service, subject to its current authorization and API | Unavailable until the service is present, the user authorizes SA4C, and a supported API call succeeds |
| ADB | An explicitly established debugging transport/session | Unavailable until a supported transport is connected and validated |
| Root | Existing superuser manager grants SA4C effective UID 0 | Available only after a fresh, successful UID 0 probe |

These contexts are distinct. Shizuku is not root. ADB shell is not root. PRoot UID simulation is not device root. No mode may silently fall back to another mode.

## Shizuku integration stages

1. Dependency and compatibility review: choose a maintained Shizuku API/client version compatible with minSdk 24, current Kotlin/AGP, and supported Android releases.
2. Discovery: detect whether the Shizuku service is available. Report service availability separately from SA4C authorization.
3. Authorization: use the documented user-facing Shizuku permission request flow. Never automate approval or suppress the user's choice.
4. Binder lifecycle: register documented binder-received/dead listeners, handle service restarts, and clear stale authorization state.
5. Capability probing: perform only a small, harmless, documented identity/capability query after authorization. Report the exact result and timestamp.
6. Feature adapters: expose narrow, individually permission-checked operations; do not provide an unrestricted hidden command bridge.
7. Tests: unit-test state transitions and error mapping; integration-test on supported physical Android versions before marking the feature operational.

## ADB integration stages

- Define supported transport explicitly (for example, a user-established wireless debugging or USB debugging session); do not imply that enabling Developer Options automatically connects SA4C.
- Require user-initiated pairing/connection through Android's documented debugging workflow.
- Store only the minimum session metadata needed; do not log pairing secrets, tokens, or command output containing sensitive data.
- Detect disconnects and expired sessions. A stale session must become unavailable, not remain green.
- Limit commands to documented, user-visible app features and show the active execution context before running them.
- Do not claim unrestricted shell, root, access to other apps' private data, or system-partition modification.

## Permission Center state model

Each integration must expose separate states rather than one ambiguous "connected" boolean:

- NOT_INSTALLED_OR_UNAVAILABLE
- SERVICE_AVAILABLE
- AUTHORIZATION_REQUIRED
- AUTHORIZED
- CONNECTED
- DISCONNECTED
- UNSUPPORTED
- ERROR

Only states actually observable through the relevant supported API may be shown. Unknown must remain unknown; do not infer authorization from package presence or Developer Options.

## Security and privacy requirements

- Standard mode remains available when optional integrations are absent or denied.
- Authorization is explicit, revocable, and checked again when the service/session changes.
- Never use exploits, privilege escalation, accessibility abuse, hidden APIs, or sandbox escapes.
- Avoid collecting unrelated device/app data. Redact secrets from diagnostics.
- Bound IPC/process timeouts and handle binder death, cancellation, and malformed responses.
- Keep Root, Shizuku, and ADB indicators visually and semantically distinct.
- Do not request Device Owner, Accessibility, VPN, notification-list, or overlay access unless a separately scoped feature genuinely needs it.

## Current implementation status

- Standard mode: represented in Permission Center and remains the default context.
- Shizuku status: Permission Center now subscribes to the runtime adapter while the screen is composed and displays live Binder/authorization state separately from service identity. It does not request permission automatically or enable remote command execution.
- Root: existing UID 0 probe is present; physical device behavior is not certified by this document.
- ADB: not integrated; current UI correctly reports that no authorized ADB transport has been integrated.
- Shizuku: API and provider dependencies are pinned to `13.1.5`, and the documented `ShizukuProvider` manifest entry is declared. A pure Kotlin state policy now distinguishes unavailable service, authorization required, authorized-but-not-connected, connected, disconnected, unsupported, and error states. A separate pure identity classifier distinguishes UID 0 (root), UID 2000 (ADB shell), other UIDs, and unknown; this is identity metadata only and does not grant or infer capabilities. `ShizukuRuntimeAdapter` now observes the documented Binder-received/dead callbacks, checks live Binder availability and API support, reads authorization only while the Binder is alive, handles permission-result callbacks, and exposes a status snapshot. Permission requests are explicit calls intended for a user-triggered UI action; the adapter does not request permission during startup. Binder death clears the live connection state and the existing pure policy reports disconnection after a prior connection. The adapter exposes identity metadata only and performs no remote command or privileged operation. Android compilation/CI and physical-device lifecycle validation are tracked separately.
- This document adds architecture guidance only. It does not add permissions, dependencies, background services, or execution capability.

## Acceptance criteria for future implementation tasks

1. Dependency/API version and Android compatibility are documented before adding a library.
2. Service availability and user authorization are represented independently.
3. User cancellation and revocation return to Standard mode without breaking terminal use.
4. Binder death/disconnect clears stale state.
5. No feature claims capabilities beyond what its API and current authorization actually provide.
6. Unit and integration tests cover success, denial, cancellation, timeout, disconnect, and unsupported states.
7. Physical-device validation is recorded separately from JVM/CI success.
