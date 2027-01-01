READ THIS FIRST (for any AI assistant working on this project, and for the user)
=================================================================================

This project is the NBW3 app (Battery & Memory Widget App, package com.mifamiliaz.nbw3), a Sketchware project.
Every time the project is changed and handed back as a zip, the app version MUST be raised. Do this on your own;
the user should not have to ask for it.

WHERE THE VERSION LIVES
-----------------------
.sketchware/data/SourceEdited/608/AndroidManifest.xml, the <manifest> tag, two attributes:

    android:versionCode="102001"
    android:versionName="v1.0.20u01"

The Sketchware project list also shows the version from .sketchware/mysc/list/608/project (encrypted: AES-128-CBC,
key and IV "sketchwaresecure", PKCS7, JSON fields sc_ver_name and sc_ver_code). Raise it together with the manifest.

(No other file is known to hold the version. If you ever find one, keep it in step and tell the user.)

THE FORMAT
----------
versionName : v<major>.<minor>.<patch>u<NN>      e.g.  v1.0.20u01   (NN = update number, two digits, 01 to 99)
              The first build of a new patch number ("u00") is written v<major>.<minor>.<patch>.0, e.g. v1.0.21.0
versionCode : an INTEGER (Android does not allow letters), worked out with this formula:

    versionCode = major*100000 + minor*10000 + patch*100 + NN

    v1.0.20u01 -> 102001        v1.0.20u02 -> 102002        v1.0.20u99 -> 102099
    v1.0.21.0 -> 102100       v1.0.21u01 -> 102101        v1.1.00u01 -> 110001

Limits: major 0-9, minor 0-9, patch 0-99, update 00-99 (00 is written ".0").
Android only installs an APK as an update when its versionCode is HIGHER than the installed one (same package name and
same signing key). The versionName is only a label. NEVER lower the versionCode, never use one for a different versionName.

THE RULE
--------
1. Whenever you change anything in the project (Java code, XML layouts or resources, the manifest, assets, strings...) and
   deliver a new zip, add 1 to the update number in BOTH places in the same delivery:

       v1.0.20u01 / 102001   ->   v1.0.20u02 / 102002   ->   v1.0.20u03 / 102003   ...   up to u99.

   Small changes count too. Several edits in one delivery = one step up, not several.
2. Do NOT step the version when no project file changed (questions, explanations, reviews with no edits), or when the user
   says to keep the version as it is.
3. After u99, continue with the next patch number on your own, without asking:
       v1.0.20u99 / 102099   ->   v1.0.21.0 / 102100   ->   v1.0.21u01 / 102101   ...
4. Never stop to ask for the next version: keep counting. After patch 99 update 99, raise minor and restart patch at 0
   (v1.0.99u99 / 109999 -> v1.1.0.0 / 110000). After minor 9 patch 99 update 99, raise major the same way.
   If the user names a version, use that one (only if its versionCode is higher).
5. Tell the user, in your reply, which version you set (for example: "Version is now v1.0.20u02, versionCode 102002").
6. Every delivery also gets an entry in the changelog (see the next section), written in the same delivery as the version step.

THE CHANGELOG
-------------
Changelogs live in the folder  .sketchware/changelogs/  (inside the .sketchware folder, NOT in the root of the zip), one file
per patch number, so no file grows too big:
.sketchware/changelogs/CHANGELOG_v1.0.20.txt, .sketchware/changelogs/CHANGELOG_v1.0.21.txt, and so on.
- One entry per delivered zip, NEWEST ENTRY ON TOP (below the title), written with the version step (rule 1).
- Entry format:

      v1.0.20u02 (versionCode 102002) - 2026-12-14
      - What was added, changed or fixed, in plain words, one line each (name the page, setting or file when it helps).
      - Anything the user should test, or any known limitation (for example "not compiled / not tested").

- Describe what the user will notice first; list the files touched only when that is useful.
- Do not rewrite or delete older entries, and do not move them into another patch number's file.
- A new patch number starts a new file. If the file for the current one is missing, create it and say so.
- No project change = no new entry (same as rule 2).

NAMING THE ZIP
--------------
Name the delivered zip   nbw3_v<major><minor><patch>_update<NN>.zip
    v1.0.20u02  ->  nbw3_v1020_update02.zip          v1.0.21u01  ->  nbw3_v1021_update01.zip
    v1.0.21.0   ->  nbw3_v1021_update00.zip
(the digits are the version numbers written together, the update number keeps its two digits).

HOW TO CHECK YOUR WORK
----------------------
    grep -n "versionCode\|versionName" .sketchware/data/SourceEdited/608/AndroidManifest.xml
Check that the code matches the formula for the name, and that it is higher than in the zip you were given.

KEEP THESE FILES
----------------
Keep this file (AI_VERSIONING_README.txt) in the root of the zip, next to the .sketchware folder, and keep the changelogs in
.sketchware/changelogs/ every time, so the next assistant finds them. Do not create a CHANGELOG file or a changelogs folder in the root.
An AI assistant has no memory of earlier chats: this file is how the rule is passed on.
