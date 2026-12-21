# Application Functional Baseline Specification
## Loop · Android · v0.1 · proposed for review

Loop is a working name. This baseline describes the intended Android product. The HTML companion illustrates it with fictional data.

### 1. Purpose and boundaries

A person who shares interesting things to a self-chat needs to retrieve them and decide what to do next. Success means a share can be saved with one confirmation, every active item has a next review, and opening something never silently clears the obligation.

Proposed first release assumptions include one person, one device, English labels, editable local reminders and no account. No WhatsApp history import, social login, automatic downloading of private posts, cloud sync, collaboration or generative recommendations. The source app controls what it actually shares.

### 2. Capture

- **CAP-01** Register Loop as an Android share target for single ACTION_SEND text/plain and image/* payloads. Accept a web address embedded in a caption, plain notes and individual screenshots. Also allow pasting text from the library. Multiple URLs in one share stay together with the first HTTP(S) URL as primary. Reject empty, unsupported or unreadable shares with a reason and a retry path.
- **CAP-02** Show a compact confirmation over the sending context with preview, editable title, category, optional intent note and proposed reminder. Save commits locally and returns to the sender with confirmation. Cancel discards the draft. Never require network, classification or notification permission to save.
- **CAP-03** Copy shared images into private storage while access is available. If copying fails, preserve draft fields while open, explain the failure and offer retry or cancellation. Never confirm a partial save.
- **CAP-04** Match exact original URLs or identical image bytes against existing records, including completed ones. Show the previous save date and offer to review the existing item, reschedule it or explicitly save another copy. Never merge notes silently.

### 3. Organization and retrieval

- **ORG-01** Each item has one category. Watch covers movies, series and video. Read covers articles and books. Try covers recipes and projects. Visit covers places. Entertainment covers music, concerts and video games. Study covers courses, lectures and study materials. Explicit study cues take priority over the hosting site. Other holds uncertain items. Source and format are separate from category.
- **ORG-02** Use local text from captions, URL paths and available on-device screenshot OCR. Prefer specific cues such as “season 2”, “recipe” or a known film URL. Conflicting or absent evidence goes to Other. Instagram alone gives no intent. Use shared title, first useful line, hostname or dated screenshot label in that order. Never overwrite manual edits. Classification failure leaves the original accessible.
- **ORG-03** Today lists all overdue items first, then today's reviews, earliest first in each group. Break ties by newest save. Show the next upcoming reminder when clear. Library and Completed show the date added and support sorting by it in either direction. Library defaults to active items newest first with next-review sorting, category filters and search across title, domain, caption, note and recognized text. Filters combine with search. Provide a clear reset and separate completed view.
- **ORG-04** Detail shows full source, saved date, image or text, intent and reminder. Support edit, open original HTTP(S) link externally, view screenshot full size, snooze, complete and confirmed deletion. Failed opens retain the record and offer copy link. Never construct a link from an image without confirmation.

### 4. Review and reminders

- **REV-01** Default to tomorrow at 19:00 local time. Offer tonight if still future, tomorrow, next Saturday and a custom future date/time. Settings control the preferred hour for new reminders. Existing schedules retain their selected local wall time across travel. Move nonexistent daylight-saving times to the next valid minute and use the first occurrence of repeated times.
- **REV-02** Explain notifications after the first save when Loop next opens. Request permission in context. If disabled, keep Today complete and offer a settings shortcut. Never promise exact delivery. Group due items into one notification per local day at the first due opportunity, with a count and no sensitive previews. Later items remain in Today and roll into the next day's summary if untouched. Explain this daily limit beside the time picker.
- **REV-03** A tap opens Today. Outstanding items remain visible until acted on. Snooze replaces the due time. Done cancels pending reminders and moves the item to Completed. Undo restores the previous schedule. Reopening later prompts for a new time. Delete removes local content, search entries and reminders. Refresh stale notifications against current state.
- **REV-04** Reconcile pending work after restart, clock changes and edits. After a missed day send at most one current summary. A setting can mute all notifications without hiding items or changing due times.

### 5. Data and quality

Each item stores a stable ID, original text and URL if supplied, private image reference if supplied, source label, title, recognized text if available, category and manual override flag, intent, created and modified timestamps, local review date/time, state and optional completion timestamp. Active requires a review time. Completed has no pending work. Persist changes atomically.

Keep records and images local, excluded from cloud backup. Explain data loss on uninstall. No background URL requests, content analytics or broad photo-library access. Treat shared text as untrusted display text. Target usable capture within one second for text on a representative midrange phone, with image processing off the UI thread. Support TalkBack labels, 48 dp touch targets, text scaling and status cues beyond color.

### 6. Release acceptance scenarios

| ID | Exercise | Expected result |
|---|---|---|
| A1 | Share a movie link offline and accept defaults | Watch, original link and tomorrow's review survive restart |
| A2 | Share a captionless Instagram URL twice | Other initially, second share offers duplicate choices |
| A3 | Save a screenshot, remove the original, then search by edited title | Private copy opens and manual category persists |
| A4 | Deny notifications and miss two days | Overdue items lead Today and remain actionable |
| A5 | Open a link, snooze it, complete it, undo | Opening preserves state, undo restores snoozed time |
| A6 | Schedule five items, reboot and cross a time zone | Local times retained, at most one summary per day |
| A7 | Delete an image and search again | No result, private copy or pending reminder remains |
| A8 | Simulate full storage, then cancel | No success message or incomplete record |
| A9 | Review with TalkBack and large fonts | All actions reachable with meaningful names |

Validate the proposed daily frequency, category vocabulary and default time in a one-week personal trial. Compare items saved with items completed, snoozed and still overdue using local records.

### Platform references

Android guidance on [receiving shared content](https://developer.android.com/training/sharing/receive) and [notification permission](https://developer.android.com/develop/ui/views/notifications/notification-permission).
