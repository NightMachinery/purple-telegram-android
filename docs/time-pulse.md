# Time pulse

Purple Settings > **Time pulse** sets the interval, idle threshold, session reset,
label and **Boldness**. Bold is the default, with a wider glow, a clear edge and
a short hold at full strength. Subtle softens the pulse, Normal uses the
original effect, and Intense adds a faint tint over the window. The preview
buttons show each of the three levels using the current choice. **Edit
pattern and colors in settings.toml** opens the config editor for the cycle and
per-level appearance.

The reminder runs with Android's foreground screen-time signal and records
physical window touches in monotonic time. Android keyguard, Telegram passcode,
a lost window focus and visible screen-time or Work Mode covers pause it. The
session resumes after a short break and resets after a break of the configured
length. Crossed intervals are consumed while their pulse is suppressed.

The glow draws on the activity's decor overlay. It can appear over the app
content without a touch or focus target. Android's **Remove animations**
setting selects one tint fade at the chosen boldness.

## settings.toml

These settings sync with the app-wide configuration. Durations must be
positive. The cycle is a nonempty array of level names. Each level accepts a
six-digit RGB color, strength from 0 through 1, and 1 through 5 breaths.

```toml
[time_pulse]
enabled_p = true
boldness = "bold"
interval = "5m"
cycle = ["gentle", "stronger", "gentle", "stronger", "gentle", "very_strong"]
idle_after = "120s"
reset_after = "5m"
label_p = true

[time_pulse.levels.gentle]
color = "#38B6A5"
strength = 0.32
breaths = 1

[time_pulse.levels.stronger]
color = "#F5AC49"
strength = 0.50
breaths = 2

[time_pulse.levels.very_strong]
color = "#EE67B3"
strength = 0.72
breaths = 3
```
