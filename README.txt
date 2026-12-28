Branch: main (the only branch any of the 4 repos has right now — nothing new created, per your request).
Drop into the same paths at repo root.

CHANGED:
  app/src/main/java/com/example/ui/QuickActions.kt      (rewritten: native / install-in-a-distro / copy-command)
  app/src/main/java/com/example/ui/Sa4cHome.kt           (QuickActions call-site + sqlmap route)
  app/src/main/java/com/example/ui/Sa4cApp.kt            (sqlmap route registered)
  app/src/main/java/com/example/shell/ShellViewModel.kt  (new: command-not-found install hint, see below)

NEW:
  app/src/main/java/com/example/ui/screens/SqlmapOptions.kt
  app/src/main/java/com/example/ui/screens/SqlmapModel.kt
  app/src/main/java/com/example/ui/screens/SqlmapJobs.kt
  app/src/main/java/com/example/ui/screens/SqlmapResults.kt
  app/src/main/java/com/example/ui/screens/SqlmapScreen.kt

WHAT I GOT WRONG LAST TIME, CORRECTED:
  I previously said the SA4C package repo had nothing published, based on SA4C-REPO's
  docs/PUBLISHING.md (which describes an old "pub branch" design). That doc is stale. The
  actual, current pipeline (SA4C-PACKAGES/.github/workflows/build-packages.yml and
  suite-packages.yml) publishes everything as GitHub *Release* assets under the tag
  "apt-aarch64" - no branch at all, which is also why your builds never needed a new branch.
  I checked the live release directly: it has 868 packages, including all 285 tools from
  SA4C-TOOLS/suite/catalog.json. The pipeline works.

THE ACTUAL sa-help BUG (now fixed):
  The published package is named "sa4c-help" (Debian package name), but the binary it
  installs is literally /usr/bin/sa-help (I downloaded and inspected the real .deb to
  confirm this). So "sa-help list" was never a code bug - it's a normal, correct, simply
  not-yet-installed package. Nothing in the app told you that, so it just said
  "command not found" with no next step.
  Fix: ShellViewModel.kt now installs a `command_not_found_handle` bash function into
  ~/.bashrc on first run. When you type an unknown command, it checks the same local
  Packages lists the "SA4C Tools (by sector)" page already reads, and if the word matches
  a published tool, it tells you the install command instead of a bare "not found":
    bash: sa-help: command not found - install it first: sa install sa4c-help
    bash: sa-help: পাওয়া যায়নি, আগে ইনস্টল করুন: sa install sa4c-help
  This works fully offline (it's just grep/awk over files already on the device) and needed
  no change to commands.txt, no CI change, no branch.

SQLMAP GUI - unchanged from the previous zip (full screen: target, profiles, grouped
  options, editable command, job list, Output/Summary/Dumps results).

ABOUT "700 TOOLS": the live catalog has 285 SA4C-specific tools (matches catalog.json
  exactly) plus ~580 ordinary bootstrap packages = 868 total published right now. If 700
  refers to something else (a future target, a different list), let me know what it's
  counting and I'll reconcile it - I don't want to guess at that one.
