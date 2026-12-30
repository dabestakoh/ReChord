# Skins

A skin changes how ReChord looks: its colors, font, corner roundness and background picture, and which player layout and styles are on. It is one file ending in `.rechordskin`, and it holds no code.

Add one in **Settings → Appearance → App skins**, from a link (`https://` only) or from a file. Midnight, Paper and Mono Square are included.

## Make one

1. Write a `skin.json`. Only `id` and one of `dark` or `light` are required.
2. Put it in a zip together with any picture or fonts it names. `skin.json` has to be at the top of the zip, not inside a folder.
3. Rename the zip so it ends in `.rechordskin`.

The smallest skin that works:

`{ "id": "com.example.night", "dark": { "background": "#0B1020" } }`

One that uses everything:

```json
{
  "format": 1,
  "id": "com.example.night",
  "name": "Night",
  "author": "Sam",
  "version": "1.0",
  "dark": {
    "background": "#0B1020",
    "surface": "#141B33",
    "onBackground": "#F2F4FF",
    "primary": "#7AA2FF",
    "switchOn": "#5B84F0"
  },
  "light": {
    "background": "#F4F6FF",
    "surface": "#FFFFFF",
    "onBackground": "#10142A",
    "primary": "#2F55C8"
  },
  "corners": 1.4,
  "font": {
    "regular": "font/Regular.ttf",
    "bold": "font/Bold.ttf"
  },
  "background": {
    "image": "background.webp",
    "dim": 0.6,
    "blur": 12
  },
  "player": {
    "layout": "VINYL",
    "theme": "SIMPLE",
    "lyricsStyle": "MOTION",
    "liquidGlass": true,
    "vinyl": { "colorMode": "CUSTOM", "finish": "MARBLED", "color": "#7AA2FF", "secondaryColor": "#0B1020" },
    "tapeDeck": { "finish": "GOLD", "colorMode": "NATURAL", "tape": "BLACK", "cover": "CENTER" },
    "speaker": { "finish": "WOVEN", "colorMode": "CUSTOM", "color": "#16171A" }
  }
}
```

## Reference

| Key | Meaning |
|---|---|
| `format` | The version of this format, currently `1`. A higher number than the app knows is refused. |
| `id` | 3 to 80 characters: lowercase letters, digits, `.`, `_` and `-`, starting with a letter or digit. Adding a skin with an `id` that is already installed replaces it. |
| `name`, `author`, `version` | Shown on the App skins page, except `version`. |
| `dark`, `light` | Colors for each mode. With only one of them, the app stays in that mode while the skin is on. |
| `corners` | Corner roundness, `0` (square) to `2`. `1` is the normal look. |
| `font` | `.ttf` or `.otf` files: `regular`, `medium`, `semibold`, `bold`, `heavy`. A missing weight uses the nearest one given. |
| `background` | `image`, a picture behind the pages. A page colored by its own artwork, such as an album, keeps that color instead. `dim`, `0` to `0.9`, lays the page color back over it. `blur`, `0` to `40`. |
| `player` | Player options, below. |

### Colors

Every color is `#RRGGBB`. Any you leave out is worked out from the others.

| Key | Where it shows |
|---|---|
| `background`, `onBackground` | Pages, and the text on them |
| `surface`, `onSurface` | Cards and dialogs, and the text on them |
| `surfaceVariant`, `onSurfaceVariant` | Raised cards, and second-line text |
| `primary`, `onPrimary` | Buttons, links and ticks, and the text on filled buttons |
| `secondary`, `tertiary`, `outline` | Lesser accents, and divider lines |
| `menu` | The long-press menus |
| `glass` | The tint of the glass bars |
| `switchOn` | A switch that is on |

Colors taken from album art, and the red used for deleting, stay as they are.

A skin is refused when its text would be hard to read: `onBackground` on `background` and on `surfaceVariant`, and `onSurface` on `surface`, need a contrast of at least 4.5 to 1. Second-line text and `primary` need 3 to 1. `dark` colors have to be dark and `light` ones light.

A background picture isn't checked for contrast, so give a busy one more `dim`.

### Player options

These are the same options as in Settings. Your own choices are kept, and come back when the skin is turned off. One you change while the skin is on stays as you set it. A value the app doesn't know is ignored.

| Key | Values |
|---|---|
| `layout` | `DEFAULT`, `VINYL`, `POSTER`, `TAPE_DECK`, `SPEAKER` |
| `theme` | The background behind the player: `DEFAULT`, `LEGACY`, `SIMPLE`, `SOLID`. Used for the `layout` the skin picks, or for all of them if it picks none. |
| `lyricsStyle` | `MOTION`, `WAVE`, `LIFT`, `PLAIN` |
| `liquidGlass` | `true`, `false` |
| `vinyl.colorMode` | `BLACK`, `ALBUM`, `CUSTOM` (uses `color` and `secondaryColor`) |
| `vinyl.finish` | `PLAIN`, `TRANSLUCENT`, `SMOKED`, `MARBLED`, `SWIRL`, `GALAXY`, `SPLATTER`, `SPLIT`, `COLOR_IN_COLOR`, `SHIMMER`, `METALLIC`, `GLITTER`, `PICTURE_DISC`, `PINWHEEL`, `TRI_COLOR`, `GOLD_RECORD` |
| `tapeDeck.finish` | `ALUMINUM`, `BLACK`, `GOLD`, `CHROME`, `SMOKED` |
| `tapeDeck.colorMode` | `NATURAL`, `ALBUM`, `CUSTOM` (uses `color`) |
| `tapeDeck.tape` | `BROWN`, `BLACK` |
| `tapeDeck.cover` | `CENTER`, `WHOLE_REEL`, `FULL` |
| `speaker.finish` | `PAPER`, `WOVEN`, `ALUMINUM` |
| `speaker.colorMode` | `GRAPHITE`, `ALBUM`, `CUSTOM` (uses `color`) |
| `speaker.fullSpeaker`, `speaker.moveWithMusic` | `true`, `false` |

### Limits

12 MB zipped, 24 MB unzipped, 16 files, and 64 KB for `skin.json`.

A backup remembers which skin was on but doesn't include its files. Restored on a phone without that skin, ReChord uses its own look.
