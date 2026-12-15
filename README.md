# Image Display

English | [简体中文](README_zh.md)

Image Display is a Fabric mod for Minecraft 26.3 that adds a fourth display entity, `image-display:image_display`, next to the vanilla `block_display`, `item_display` and `text_display`. The entity shows a picture from an image library that belongs to the save. Pictures are imported through a file picker inside the game, each one receives an image id, and entities and items are bound to that id. The accepted formats are PNG, JPEG, GIF, WebP and BMP, and GIF and WebP pictures can be animated.

## Features

- A display entity that draws a picture from the save's image library at its own width and height.
- An item, `image-display:image_display`, that places the entity and can carry a bound picture.
- One image library per save, with import through an in-game file picker, rename and delete.
- Entity settings for size, aspect ratio lock, emissive, double-sided, animation and frame rate.
- The `/idp` command for scripts and operators.
- A key binding that opens the image library.

## Requirements

| Component | Version |
|---|---|
| Minecraft | 26.3 or newer |
| Fabric Loader | 0.20.1 or newer |
| Fabric API | `*` in the manifest; built against `0.169.0+26.3` |
| Java | 25 or newer |

The WebP decoder, TwelveMonkeys ImageIO `3.15.3`, and its dependencies are added with `include` in `build.gradle`, so they ship inside the mod jar and need no separate installation.

## Installation

1. Install Fabric Loader for Minecraft 26.3.
2. Put `image-display-0.1.0.jar` and the Fabric API jar into the `mods` folder.
3. Install the mod on the client and on the server. The server stores the library and registers the entity; the client provides the screens, the decoder and the renderer. In single-player the integrated server runs inside the same game.

## Quick Start

1. Take `image-display:image_display` from the creative inventory, in the Tools and Utilities tab. The mod adds no recipe.
2. Hold the item and right-click in the air, or sneak and right-click a block. The "Bind an Image to the Item" screen opens. Select a picture and press "Apply"; the tooltip of the item then shows the first eight characters of the image id.
3. Right-click a block to place the entity. It appears at the centre of the block next to the clicked face, with the front of the picture facing you; on the top face it is raised by half its height. The picture is one block wide, and its height follows the picture's proportions. An item without a picture places an entity that shows nothing.
4. Right-click the entity to open its settings.
5. Press `I` to open the image library.

To create an entity with a command instead of the item, see [Creating Entities with /summon](#creating-entities-with-summon).

## Image Library

The library belongs to the save. It opens with the `I` key and with `/idp gui`, and its list is also shown in the item and entity screens. Every entry shows a thumbnail, the name, and the format with the pixel size and the file size. The newest picture is listed first.

### Importing

Press "Import image..." to open the file picker, titled "Choose an image file". The picker browses the file system of the client: it lists directories and files with the extensions `png`, `jpg`, `jpeg`, `gif`, `webp` and `bmp`, and it starts in the directory used last, or in the game directory the first time.

The client reads the chosen file and decodes it. A file larger than 16 MiB, or one that the decoder rejects, is not uploaded. The picture is named after the file name without its extension and is sent to the server, which stores it and sends the updated list to every player. Import, rename and delete require the gamemaster permission, which is level 2; other players can only select pictures.

### Formats

| Format | Extensions | Can be animated |
|---|---|---|
| PNG | `.png` | no |
| JPEG | `.jpg`, `.jpeg` | no |
| GIF | `.gif` | yes |
| WebP | `.webp` | yes |
| BMP | `.bmp` | no |

The server identifies the format from the first bytes of the file and reads the pixel size from the header. It does not decode the pixels, so the file extension matters only to the file picker.

### Limits

| Limit | Value | Checked by |
|---|---|---|
| File size | 16 MiB | Client before upload, server on receipt |
| Width and height | 8192 pixels per side | Server from the header, client decoder |
| Pictures per library | 512 | Server |
| Total size of a library | 512 MiB | Server |
| Frames per animation | The first 512 frames are kept | Client decoder |
| Decoded pixels per picture | 4096 × 4096 across all frames | Client decoder |

An animation that exceeds the pixel budget loses its later frames and loops over the frames that remain. A picture that exceeds the budget on its own is scaled down to fit it.

### Storage

Picture files are written to `image_display/images/<id>.img` inside the world folder, for example `saves/my-world/image_display/images/<id>.img`. The list of pictures is saved with the world as the saved data `image-display:images`. Nothing is shared between worlds.

### Image ids

Each picture receives a random UUID as its id. The client generates it at import, and the server accepts only ids in the 36-character UUID form, which keeps file names inside the image folder. The id is the file name on disk, the value used by the commands, and the value of the `image-display:image_id` item component. The library screen shows it as `ID: <id>`, and `/idp images` prints it after the details of each picture, where a click on it copies it.

### Rename and delete

Rename changes the display name only; the id and the file name stay as they are. Names are limited to 64 characters. Control characters and `\ / : * ? " < > |` are replaced with `_`, and an empty name becomes `image`.

Delete, in the library screen or with `/idp delete`, removes the file and the list entry and tells every client to drop the picture. Entities and items that still carry the id are not changed, and an entity bound to a deleted picture shows the missing texture.

## Entity Settings

Right-click an entity to open "Image Display Settings". The screen is available to the player who placed the entity and to players with the gamemaster permission. The same values can be set with `/idp`. An entity whose `open_ui` is off, by `/summon` or by `/idp openUi`, does not open the screen, and the click passes through to whatever is behind it.

| Setting | Values | Default | Effect |
|---|---|---|---|
| Width | 0.05 to 64 blocks | 1 | Horizontal size of the picture |
| Height | 0.05 to 64 blocks | 1 | Vertical size of the picture |
| Lock aspect ratio | on, off | on | While on and a picture is selected, typing a width or a height computes the other value from the picture's proportions |
| Emissive | on, off | off | The picture is drawn with the emissive translucent render type instead of the plain one |
| Double-sided | on, off | on | While on, the back shows the picture mirrored; while off, nothing is drawn from behind |
| Animated | on, off | off | The frames of a multi-frame picture follow each other |
| Frame rate | 0.1 to 60 frames per second | 10 | Speed of the animation |
| Facing | Fixed, Vertical, Horizontal, Center | Fixed | How the picture turns towards the camera: Fixed never turns, Vertical turns around the vertical axis to face the player, Horizontal turns around the horizontal axis, Center always faces the camera |

A new entity is 1 × 1 blocks. The item, `/idp spawn` and `/summon` with only an image id make it one block wide, with the height taken from the picture's proportions. "Clear image" removes the picture and keeps the size, the flags, the facing and the frame rate.

The frame is chosen from the world's game time: the frame index is `floor(seconds × frame rate) mod frame count`. Delays stored in the file are ignored, and the animation pauses while the game is paused. A still picture always shows its first frame. An entity whose picture is not loaded yet, or cannot be decoded, shows the game's missing texture.

The renderer extends the vanilla `DisplayRenderer` and draws the picture inside it, so the picture follows the vanilla display data of the entity:

- The transformation: translation, rotation and scale, interpolated between updates.
- The billboard constraint: `FIXED`, `HORIZONTAL`, `VERTICAL` or `CENTER`, the same one the other display entities have. The screen and `/idp billboard` set it, and `/summon` and `/data` read and write it as they do for the other display entities.
- The brightness override, which replaces the light sampled at the entity's position.
- The shadow radius and strength.
- Frustum culling uses a bounding box that the mod computes from the picture size and the transformation.

The glow colour override is drawn by the renderer, which submits the quad a second time with the outline render type. The width and height of the picture are read every frame and are not interpolated.

## Creating Entities with /summon

The entity type is registered as `image-display:image_display`, so `/summon` creates it directly, with or without data:

```
/summon image-display:image_display ~ ~1 ~ {image_id:"<id>"}
```

The id is shown in the library screen and by `/idp images`, where a click on it copies it. The position is the centre of the picture. The picture faces south, towards a player who stands south of it, unless `Rotation` says otherwise. An entity created without an `image_id` shows nothing until a picture is bound with `/idp image` or the settings screen.

| Key | Type | Default | Effect |
|---|---|---|---|
| `image_id` | string | empty | The picture to show; an id that the library does not have shows the missing texture |
| `image_width` | float | 1 | The width in blocks, from 0.05 to 64 |
| `image_height` | float | follows the picture | The height in blocks, from 0.05 to 64 |
| `emissive` | boolean | false | The picture is drawn with the emissive render type |
| `double_sided` | boolean | true | The back shows the picture mirrored; when off nothing is drawn from behind |
| `animated` | boolean | false | The frames of a multi-frame picture follow each other |
| `frame_rate` | float | 10 | The speed of the animation in frames per second, from 0.1 to 60 |
| `open_ui` | boolean | true | A right-click opens the settings screen; when off the click passes through to whatever is behind the entity |

A size that is left out follows the picture's proportions: with neither value the picture is one block wide, with only `image_width` the height is derived from it, and with only `image_height` the width is derived from it. A picture that the library does not have is taken to be square. Sizes and frame rates outside their range are clamped.

`flags` holds the same three switches as a bit mask, 1 for emissive, 2 for double-sided and 4 for animated, and is the form the game saves. A named switch that is present wins over the bit.

The data of a vanilla display entity is read as well, for example `transformation`, `billboard`, `brightness`, `glow_color_override`, `shadow_radius` and `view_range`. Its `width` and `height` keys are the culling box of a vanilla display entity and do not size the picture; use `image_width` and `image_height` for that.

```
# A picture twice as large, at its own proportions
/summon image-display:image_display ~ ~1 ~ {image_id:"<id>",image_width:2f}

# A 3 x 2 picture that glows and always turns towards the player
/summon image-display:image_display ~ ~1 ~ {image_id:"<id>",image_width:3f,image_height:2f,emissive:1b,billboard:"center"}
```

## Commands

All subcommands are registered under `/idp`.

| Command | Arguments | Permission | Effect |
|---|---|---|---|
| `/idp gui` | none | Any player | Opens the image library |
| `/idp images` | none | Level 2 | Lists the pictures, newest first, with the count and the total size; the id of each picture is shown and can be copied with a click |
| `/idp spawn <image>` | Image id | Level 2 | Creates an entity at the source position, one block wide, with its front facing the source |
| `/idp image <entity> <image>` | Entity selector, image id | Owner or level 2 | Binds a picture, keeping the entity's width |
| `/idp image <entity> clear` | Entity selector | Owner or level 2 | Removes the picture, keeping the size |
| `/idp size <entity> <width> <height>` | Entity selector, two sizes | Owner or level 2 | Sets the width and the height independently |
| `/idp width <entity> <width>` | Entity selector, one size | Owner or level 2 | Sets the width; the height follows the proportions |
| `/idp height <entity> <height>` | Entity selector, one size | Owner or level 2 | Sets the height; the width follows the proportions |
| `/idp fit <entity>` | Entity selector | Owner or level 2 | Keeps the width and restores the picture's proportions |
| `/idp emissive <entity> <enabled>` | Entity selector, `true` or `false` | Owner or level 2 | Switches emissive |
| `/idp doubleSided <entity> <enabled>` | Entity selector, `true` or `false` | Owner or level 2 | Switches double-sided |
| `/idp openUi <entity> <enabled>` | Entity selector, `true` or `false` | Owner or level 2 | Switches whether a right-click opens the settings screen |
| `/idp animate <entity> <enabled>` | Entity selector, `true` or `false` | Owner or level 2 | Switches the animation |
| `/idp animate <entity> <enabled> <fps>` | Entity selector, `true` or `false`, frame rate | Owner or level 2 | Switches the animation and sets the frame rate |
| `/idp billboard <entity> <mode>` | Entity selector, `fixed`, `vertical`, `horizontal` or `center` | Owner or level 2 | Sets how the picture turns towards the camera |
| `/idp delete <image>` | Image id | Level 2 | Deletes a picture from the library |
| `/idp rename <image> <name>` | Image id, the rest of the line | Level 2 | Renames a picture |

- Level 2 is the gamemaster permission, `Permissions.COMMANDS_GAMEMASTER`.
- Owner or level 2: the player must own the entity or have the gamemaster permission. A command block or the console is not checked. `/idp spawn` makes the player who ran it the owner.
- `/idp gui` fails when the source is not a player.
- `<entity>` is a selector for a single entity, for example `@e[type=image-display:image_display,limit=1]`. A selector that matches another kind of entity is rejected.
- `<image>` is an image id. The command suggests the ids in the library.
- A size is a number from 0.05 to 64, and a frame rate is a number from 0.1 to 60.
- The proportions used by `width`, `height` and `fit` are those of the bound picture, or the entity's current ratio when the picture no longer exists.

## Key Bindings

| Key binding | Default | Action |
|---|---|---|
| `key.image-display.open_library` | `I` | Opens the image library when no other screen is open |

The binding is listed in the Image Display category of Options → Controls → Key Binds, where it can be reassigned.

## Building from Source

```
./gradlew build
```

The jar is written to `build/libs/image-display-0.1.0.jar`.

## License

Image Display is released under [CC0 1.0 Universal](LICENSE).
