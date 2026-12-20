# Known issues

Contract and behaviour gaps found but deliberately not fixed yet, with enough detail to act on
without rediscovering them. Delete an entry when it lands.

---

## TalkBack with a physical remote bypasses the app's d-pad wiring

**Found:** 2026-11-10, tracing "Left from Home always reaches Sign out" on the Shield with its own
remote (TalkBack 14.2 leanback; the Google TV emulator behaves the same).
**Status:** open for navigation inside content. See design-system §6.3, §11.2 and §11.3.1
for the spine and hero geometry.

On 2026-12-19 a virtual HID remote on Google TV API 34 with TalkBack 14.0 reproduced Right
from Switch profile leaving the rail expanded while reading a Home heading. The expanded rail now
exposes one route to the pane entry. Right from both account actions returned to the Home hero.
The sign-out dialog previously let the cursor escape to the rail. With the covered controls cleared
and distinct trigger and confirmation labels, TalkBack entered on Cancel and returned to Sign out
on Back at Compact, Standard and Large. The Search and Music track menus kept the rail out of
reach and returned to More on dismissal. The first track was announced on entry with the pane
target confined to the outer edge of the rail. These checks used a test profile and local data.
The SHIELD physical remote still needs a separate pass.

TalkBack for TV takes Up, Down, Left and Right from a real remote itself
(`Pipeline ... focusDirection= action=NAVIGATE direction=N ... inputMode=2`). It searches the
accessibility tree by geometry from its cursor, then sends `ACTION_FOCUS` and
`ACTION_ACCESSIBILITY_FOCUS` to the winner. The app never receives the key. A search that finds
nothing fails silently (`success=false`). Back and Select still reach the app. So none of the
following runs for a TalkBack user holding a remote:

- `focusProperties` edges: hand-wired targets and `FocusRequester.Cancel` pins alike.
- `onKeyEvent` / `onPreviewKeyEvent` handlers on the arrows.
- Focus memory that a requester walks onto a remembered card.

Seen so far:

- **The hero's pages never turn.** Right on the hero finds nothing to its right and fails, so a
  TalkBack user cannot reach the second page.
- **Rails and grids ignore focus memory.** Down from the hero reads the Continue Watching heading,
  then the card under it, not the remembered card. `AnnouncedSectionMove` and `AnnouncedLazyMove`
  never run: TalkBack scrolls lists itself.
- **Input focus and TalkBack's cursor drift apart.** When the cursor moves onto a node that is not
  input-focusable (a rail heading, "Signed in as …"), input focus stays where it was.
  Back from movie details can also restore input focus to the original card while TalkBack
  reads the Continue Watching heading. This happened before and after aligning the summary
  with Play on Google TV API 34 with TalkBack 14.0 and a virtual HID remote.

TalkBack checks are still pending for deeper details sections, extras rails, season chips,
the player chrome's Cancel pins, the up-next card, dialogs, the library and music panes' header
chains, Search, Quick Connect, and the watch room screen and Watch Together dialog. VoiceView
on the Firestick is untested too.

**Why earlier passes missed it.** `adb shell input keyevent` (and `input dpad keyevent`) is
injected after the accessibility input filter, so TalkBack never sees those keys and the app
handles them. Every TalkBack pass before 2026-11-10 drove the d-pad that way.

**How to test it.** Drive a virtual remote through `/system/bin/hid`: a uhid consumer-control
device with descriptor `05 0C 09 01 A1 01 15 00 26 FF 03 19 00 2A FF 03 75 10 95 01 81 00 C0`,
with `"bus": "bluetooth"` (required on Android 11). Send two-byte usage reports: 0x41 select,
0x42 up, 0x43 down, 0x44 left, 0x45 right, 0x224 back, `[0, 0]` to release. Writing to the real
remote's `/dev/input/event2` is denied by SELinux. Read TalkBack's verbose log for
`action=SPEAK`, as in the TalkBack tracing notes.

**Where a fix starts.** Under TalkBack the accessibility tree's geometry is the navigation model,
so every hand-wired edge needs a geometric equivalent or an accessibility action. Fixes found so
far:

- Hide what TalkBack must not land on (the collapsed spine).
- Size a node so the right neighbour is geometrically next to it (the hero's text column).
- Possibly a custom accessibility action for page turns (TalkBack on TV reaches actions through
  its menu).

Audit screen by screen with the virtual remote before changing code.

---

## A watch room cannot be edited

**Found:** 2026-11-13, building the room screen (design-system §11.10.1).
**Status:** partly fixed 2026-11-16. The owner can now change who is invited (**Edit invitees**,
`PUT /api/watch-rooms/{id}/members`), and an invitee can leave (`POST /api/watch-rooms/{id}/leave`).
The room's mode, audio and subtitles are still fixed when it is created; the server has no route to
change them.

## An empty watch room forgets where it was

**Found:** 2026-11-13, reading `server/cmd/api/watch_room_ws.go`.
**Status:** open, server-side.

The server keeps a room's position in memory only, and drops it when the room's last connection
closes or the server restarts: the next viewer finds it paused at 0. A TV that comes back to such
a room alone puts its own position back (§11.10.1), but a viewer opening it later, after
everyone has left, starts the movie over. The fix is the server's: keep the last position with
the room.

## A watch room's drift is corrected only on room events

**Found:** 2026-11-13, matching the web client's sync (§11.10.2).
**Status:** open, by design for now.

A member's player is matched to the room when someone plays, pauses or seeks, when it connects,
and when its own engine comes back — never in between. A TV that rebuffers falls behind and stays
behind until the next event. The web client behaves the same. A periodic check (re-follow every
so often, or after each rebuffer) would close it; the cost is a seek, and a rebuffer, whenever two
members' players disagree by more than 1.5 s.

## Seeking far in a watch room waits on its one encoder

**Found:** 2026-11-13, reading the room's HLS session (§11.10.2).
**Status:** open, server-side.

A room has one HLS session from 0, never rebased, so a far seek waits for the room's encoder to
reach it: the player's long-poll and 503 budget, minutes for a transcode. A remux room's playlist
is a live EVENT playlist until FFmpeg finishes, and ExoPlayer clamps a seek past its live edge,
so a member who joins late or jumps ahead trails the room until the encoder catches up. The
server would need seekable room sessions (a second session window, as personal sessions rebase).

## A command made while a room's link is down stays on that TV

**Found:** 2026-11-13, building the room's reconnect (§11.10.1).
**Status:** open, deliberate.

While a room's socket is reconnecting, a play, pause or seek moves only that TV, and the room's
state wins once the link is back — unless the TV was the only one there, when it puts its own
position back. Queueing the commands for the reconnect would replay a viewer's pauses onto a room
that moved on without them.


---

## The details hero's text column fails contrast in the light palette

**Found:** 2026-11-21, from a review comment on the hero's missing-backdrop stand-in.
**Status:** open, and not visible in the app: `IglooTheme` defaults `darkTheme = true` and no
caller passes anything else, so the light palette is specified (§3) and tested but never shown.

`DetailsHero` paints its picture, the black side scrim, then a vertical fade into `background`
from 0.45 of its height to its bottom edge. The header is bottom-anchored, so its lower lines sit
deep in that fade. In dark the canvas is `#0A1322` and white text holds. In light the canvas is
`#F2F7FC`, and the fade puts near-white under the over-media text: the remaining-time caption
under Play stands where the fade is most of the way to the canvas, and the facts and genre lines
above it stand on a ground the fade has already lightened.

Controls are covered: chips and Ghost buttons carry `OVER_MEDIA_CONTROL_FILL`, and the
destructive outline carries its heavier fill for exactly this reason (§3.2). Bare text is not.

This is the hero's own design, not one picture's: it holds for a decoded backdrop, for the
blurred-poster stand-in and for the bare missing-media tile alike (the tile is fixed navy so that
all three read the same). Before the stand-in, a title with no art used token text on the canvas
and was readable in light; it now shares the hero's treatment and this gap with it.

Fix when a light theme ships: either end the fade above the header's text (the picture then meets
the canvas at a hard edge, or the fade moves below the header), or give the text column a ground
in light. Both change every details page, so they belong with the light theme's own pass.

## TalkBack opens the profile picker on its heading, not on the focused tile

**Found:** 2026-12-19, walking picker → PIN with a virtual HID remote (Google TV API 34,
TalkBack 14.0) while redesigning the PIN screen (design-system §11.1.2).
**Status:** open. Not seen on a SHIELD or Fire TV yet.

The picker (§11.1.1) focuses the last-used tile, but TalkBack reads "Heading. Who's watching?"
and leaves its cursor there, both on launch and on Back from the PIN screen. The heading and the
server origin under it are labelled text that cannot take focus, so Select on either does
nothing, and it takes two Downs (heading → origin → tile) before "Jose, PIN required. Button" is
heard and Select signs in.

The PIN screen had the same shape and is fixed: its pane title carries the heading, its first
focus is announced (`requestFocusAnnounced`), and its text is a reading stop only after that
(§11.1.2 "With a screen reader"). The picker, the sign-in screen and the server prompt share
`AuthSurface` and should get the same pass together.

## SHIELD subtitle recovery verification

On Google TV API 34, the subtitle 404 fixture continued playback in the same HLS session
in 30 consecutive runs. Hardware verification is pending. On a SHIELD, switch subtitles
during HLS playback, then select an unavailable track. Check that the player reports the
failure once, preserves the playhead and audio choice, and continues in the same session.
Repeat while paused and check that playback stays paused. The emulator regression test
also covers a subtitle failure during a seek outside the session followed immediately by
a seek back into range. On the SHIELD, check that the final seek completes and playback
can resume from that position.
