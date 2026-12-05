# Third-party logos

The owner supplied these files. Nothing here is downloaded from the web by the build or by anyone else.

A logo is `<slot>-<variant>.<type>`:

- slot: `geely`, `livan`, `chery`, `baic`, `changan`, `jetour`, `jac`, `gac`, `proton`, `carbitlink`, `qdlink`, `android-auto`
- variant: `white` (shown on the dark theme), `dark` (shown on the light theme), `color` (shown on both when it is the only one)
- type: `.svg` (with a `viewBox`) or `.png`

A slot with no file shows its name in type (today: `livan`, `carbitlink`, `qdlink`). A file that does not follow this name is refused by the build.

An SVG here holds shapes only: no metadata, comments, scripts or addresses other than the SVG namespace (a test checks this). The colours in these files are the brands' own, not tokens of `site/DESIGN.md`; the colour test leaves them out on purpose.
