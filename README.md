# Ring Tracker

A private Android app that tracks your ring cycle and rings a full-screen alarm on swap days.
All data stays on your phone. There is no account, no server, and no internet access.

## What it does

- Tracks the cycle in sets of 3 rings, with a 7-day break counted from the day the last ring actually comes out
- Every date comes from the days you actually tap, so a late swap shifts everything after it
- After each ring you choose: **put in a new ring** or **start break week**
- After ring 3 the usual choice is break week. Putting in a new ring instead (to skip your period) asks you to confirm, then counts as ring 1 of the next set
- Full-screen, alarm-clock style alarm at 8am (changeable) that keeps going until you tap one of the choices
- The alarm says exactly what is due: "Ring 3 comes out TODAY", with both choices as big buttons
- Push the alarm back freely: 15 min, 1 hour, 3 hours, tomorrow, or any time you pick
- If nobody answers, the alarm goes quiet after 5 minutes and comes back 10 minutes later, until you mark it done
- Bleeding start/stop log, separate from the ring dates
- During break week, one notification a day (default 9am, changeable) asks if bleeding has started, until you say yes
- Month-by-month calendar: ring-in days, break weeks and bleeding days from what you logged, with future dates projected from your most recent entry (tap any day for details)
- "Add to Google Calendar" button on the Calendar screen: writes all-day ring and break-week events (break weeks in red) (about 6 months ahead) into a calendar on your phone, which Google Calendar syncs. Tapping again replaces the earlier events; a Remove button deletes them. Pick a private calendar, since anyone who can see it will see the events
- Free-text notes
- Log screen where you can delete any entry to fix a mistake
- Export / import a backup file for a new phone

## Get the APK (GitHub builds it for you)

1. On github.com create a **new private repository** (private matters: the signing key is in the project).
2. Upload everything in this folder to it, including the hidden `.github` folder.
   Easiest on a computer: unzip, then drag all the contents into the repo's "Add file > Upload files" page.
3. Open the repo's **Actions** tab. The "Build APK" workflow starts by itself (or choose it and press **Run workflow**).
   The first build takes about 5 to 8 minutes.
4. When it turns green, open the repo's **Releases** (right-hand side of the repo page) and download `app-release.apk`
   on your phone while signed in to GitHub. The APK is also attached to the workflow run as "ring-tracker-apk".
5. Open the downloaded file. Android will ask you to allow installs from your browser. Allow it, then install.
   If Play Protect warns about an unknown app, choose "Install anyway" (it is your own app).

If the build goes red, open the failed run, copy the red error text, and send it to me. I'll fix it.

Updates: new builds install over the old one and keep your data, because the signing key never changes.

## First-run setup on the Samsung S24 Ultra (important)

Open the app, then go to **Settings** and fix every row that doesn't say OK:

1. Notifications allowed
2. Full-screen alerts allowed
3. Battery set to unrestricted

Then do the Samsung-only steps, because Samsung otherwise puts apps to sleep and silently kills alarms:

- Settings > Battery > Background usage limits: turn off "Put unused apps to sleep"
- Make sure Ring Tracker is NOT under "Sleeping apps" or "Deep sleeping apps"
- Add Ring Tracker to "Never sleeping apps"
- Settings > Apps > Ring Tracker > Battery: choose **Unrestricted**

Finally press **Test the alarm** in Settings, lock your phone, and check that the full-screen alarm shows over the lock screen and makes sound.
Do this test once a month or after any big phone update.

Also check your phone isn't in Do Not Disturb with alarms muted, and that alarm volume is up.

## First start

Open **"Something's off? Set what's happening now"** on the home screen (or "Set up" on a fresh install),
pick which ring is in (or break week) and the day it went in / came out. The app plans everything from there.

## Notes

- Dates always follow what you tap. If you tap "swapped" a day late, choose "Yesterday" or "Another day..." so the record matches reality.
- After ring 3 the first button is "Start break week". "Put in a new ring (skip period)" is the second button and asks "Skip your period?" before it records anything.
- Skipping works as often as you like: each new set is another 3 rings, and you choose again at its ring 3.
- If you make a mistake, open **Log**, delete the wrong entry, and the app steps back.
- Medical questions about what to do after a missed or extra ring are for your pharmacist or prescriber. The app only tracks dates.
