# SA4C Root and Permission Architecture

## Privilege modes

SA4C must report the execution context honestly. These modes are distinct and must never be silently substituted for one another.

- **Standard mode:** commands run with the Android app's normal Linux UID and app sandbox permissions.
- **ADB mode:** a separately authorized debugging session. It is not Android root, and its capabilities depend on the connected debugging transport and Android version. This mode is an architecture target; this change does not claim to implement an ADB bridge.
- **Root mode:** commands are launched through an installed superuser manager (for example, an existing `su` implementation) only after the user grants its authorization prompt. SA4C does not obtain root by exploiting the device or bypassing Android security.

## Root detection contract

Finding an executable named `su` means only that a candidate binary exists. It does not prove that the device is rooted or that this app has permission.

The code now has an explicit Standard / ADB / Root mode model and an availability policy. Standard mode is always available; ADB is unavailable until its own transport is authorized; Root is available only after the effective-UID probe confirms UID 0. This is a policy model, not yet a user-facing mode selector.\n\nThe current probe runs the harmless identity query `su -c "id -u"` and confirms Root only when the process exits successfully and reports effective UID `0`. Results are classified as:

- `SU_NOT_FOUND`
- `AUTHORIZATION_DENIED`
- `ROOT_CONFIRMED`
- `NOT_ROOT`
- `TIMED_OUT`
- `ERROR`

The result is not cached as permanent authorization. Callers should probe when entering Root mode and handle denial, cancellation, timeout, and errors without claiming Root access. A PRoot userland prompt or UID simulation must never be labelled Android device Root.

## Scope of this change

This iteration adds the result model, a real effective-UID probe, and JVM tests for result classification. It does not yet add a Root/ADB mode selector to the Compose UI, a persistent permission center, or an ADB transport. Those require separate UI and integration work and must be reported as incomplete until tested on a physical device.

## Safety and execution requirements

- Keep Standard mode available when Root is absent or denied.
- Never silently retry a denied Root command in another privilege mode.
- Never attempt hidden privilege escalation, exploit chains, or security-control bypass.
- Keep Root authorization user-visible and controlled by the installed superuser manager.
- Bound process execution time and surface failures clearly.
