# Delete my messages in a group

Open **Delete my messages…** from the overflow menu after sending a message
in a basic group, supergroup or forum topic. From a forum topic the action
covers that topic. From the group profile it covers the whole group.

The rule sheet remembers the last rules on this device and leaves room for
the status bar at full height. Date, content, origin, replies and pinned
protection all apply together. Within content and origin, any selected choice
can match. The caption choice applies to media.
Choose a rolling range or select both dates to include whole days in the
device’s time zone. Pinned messages are protected by default.

**Preview matches** opens a list of up to 100 newest matching messages while
the exact count continues in the background. Tap a result to jump to it,
then go back to continue the preview. Each row shows its content type’s icon.
Changing a rule clears the preview and its count. The separate red confirmation
gives the count, every active rule and the group. In an album, only matching
messages are deleted. Group admins
can separately opt in to removing their reactions across the whole group.

The dock shows progress beneath the player on the chat list, chats and forum
topic list. Work Mode follows the account's group visibility for the dock
name and avatar. One deletion runs per account. The confirmation can queue
a deletion, whose count is refreshed when it starts. Cancel lets an
in-flight write finish and stops before the next request. The dock shows the
result, and cancellation also posts a toast.

The fast admin path is available only for an entire supergroup with the
delete-messages right, all time, and every filter and protection off.
Otherwise the app pages Telegram search by signed-in sender, group or topic
and date. One server-supported content type can narrow the query. Android
verifies each candidate locally and sends at most 100 IDs per deletion
request. It waits out flood limits, splits batches rejected for bad IDs, and
recounts after deletion or cancellation. An in-progress deletion stays
in memory while the app runs.

The group overflow hooks are in `ChatActivity` and `ProfileActivity`.
`ChatActivity`, `DialogsActivity` and `TopicsFragment` host the dock. The
rule sheet uses Telegram's BottomSheet, HeaderCell, CheckBoxCell and date
picker from AlertsCreator. The preview uses ActionBar, RecyclerListView and
TextDetailCell, then passes the selected message ID to Telegram’s chat
navigation. Confirmation uses AlertDialog. The dock shares
FragmentContextView’s AnimatedLinearLayout stack and theme keys.

Run the `delete-mine` host suite for rule combinations, forward origins,
partial albums, date and topic scope, search-path selection and batch
isolation. For on-device verification, use a throwaway group and seed text,
photos with and without captions, grouped photos, voice, stickers, polls,
links and forwards. Compare each preview and recount to the messages
expected to match.
