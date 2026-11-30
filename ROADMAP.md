# School Alarm: feuille de route

Android app (Kotlin, no UI libraries) that plans school alarms from the Pronote timetable.
Builds on GitHub Actions; every push to `main` publishes a Release with `app-debug.apk`.
Install/update link: https://github.com/liylounash-afk/SchoolAlarm/releases/latest/download/app-debug.apk

## Done
- Timetable built in (`Timetable.kt`), week A/B rhythm, leave time from route distance + traffic margin
- Alarms: bag/toilet, leave, lunch -> back to school; each with its own sound, vibration, test button
- Only rings when the phone is near home; nothing repeats; Stop works from the lock screen
- Whole app in French, Pronote-style green look, bottom tabs
- Pronote login by QR code (Pawnote.kt), homework + grades sync, refresh every 3 h
- No homework notifications from 20h to 7h (droit à la déconnexion)
- Vacation pause for the alarms
- Fixed signing key, so updates install over the old app

## To check on a real phone (not tested yet)
- [ ] Pronote QR login works with the school's Pronote (library last updated Oct 2024)
- [ ] Lock-screen notification shows all classes; Stop button works
- [ ] Alarm sounds are loud enough; "ting ting" and "sonnerie" play once and stop
- [ ] Home check: alarms stay silent when away from home
- [ ] School search finds GSU Honoré de Balzac (Kénitra)

## Ideas
- Use the timetable from Pronote instead of the built-in one (cancelled classes, room changes, replacements)
- Use Pronote holidays to pause the alarms automatically
- Tests/evaluations tab (Pawnote `evaluations`)
- Home-screen widget with the next alarm and the day's classes
- Dark mode
- Real traffic (needs a paid routing API)

## How to continue in a new session
Say: "continue the roadmap". Read this file, `Timetable.kt` (data), `Planner.kt` (alarm maths),
`PronoteSync.kt` (Pronote), `MainActivity.kt` (screens). The new timetable each term goes in `Timetable.kt`.
