# Delete my messages in a group

Open **Delete my messages…** in a basic group or supergroup's overflow menu
after sending a message there. In forums the range applies to the whole group.
All time is preselected. The rolling choices use elapsed time and the two
custom dates include both full days in the device's time zone.

The first dialog previews the group, count and method. A separate red action
confirms deletion for everyone. The preview counts eligible search results because Telegram’s
search total can include service messages. Group admins can also select removal of their
own reactions across the whole group, regardless of the message date range.

After confirmation the strip below the top bar shows the group and progress.
It stacks beneath the player's FragmentContextView on the chat list, chats
and the forum's topic list. Work Mode hides the name and avatar when the
account's preset hides the group. One deletion runs per account. The
confirmation can queue a second deletion, whose count is refreshed when it
starts. Cancel lets a request already sent finish and stops before the next
one. The strip displays the result and remaining count before closing.

For an all-time supergroup deletion with the delete-messages right, the app
repeats Telegram's participant-history deletion until the server returns
offset zero. Otherwise it searches by the signed-in sender and date, verifies
the sender and group on each result, and sends up to 100 ordinary message IDs
per request. It waits out flood limits, splits a batch rejected for a bad ID,
and skips a singleton that still fails. The server count is refreshed after
deletion so a partial result or cancellation can show what remains. This runs
in memory while the app process is alive.

The only UI hooks are the group overflow row and dock installation in
`ChatActivity` and `TopicsFragment`, and dock installation in
`DialogsActivity`. The dialogs reuse Telegram's AlertDialog, RadioColorCell,
CheckBoxCell and date picker from AlertsCreator. The dock uses the same
AnimatedLinearLayout stack and color keys as FragmentContextView, with
Telegram's BackupImageView, AvatarDrawable and LineProgressView.

Use the host suite named `delete-mine` for range, path selection and batch
checks. On-device exercise both the admin all-time path and a custom date
range with fresh messages in a throwaway test group.
