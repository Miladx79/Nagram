Fonts bundled for the photo/story editor text tool (PaintTypeface).

All of them are unmodified upstream static font files licensed under the
SIL Open Font License, Version 1.1. The full license text, with each
font's copyright line, is in the matching `<Font>-OFL.txt` next to this file.

| Asset | Font | Version | Source |
|---|---|---|---|
| p_montserrat.ttf | Montserrat Bold | 9.000 | https://github.com/JulietaUla/Montserrat |
| p_playfair.ttf | Playfair Display Bold | 1.200 | https://github.com/google/fonts/tree/fbfca6e0a39416f6b2c6c955b6591888c0f4b2b0/ofl/playfairdisplay/static |
| p_pacifico.ttf | Pacifico Regular | 3.001 | https://github.com/google/fonts/tree/main/ofl/pacifico |
| p_lobster.ttf | Lobster Regular | 2.100 | https://github.com/google/fonts/tree/main/ofl/lobster |
| p_bebas_neue.ttf | Bebas Neue Regular | 2.000 | https://github.com/google/fonts/tree/main/ofl/bebasneue |
| p_dancing_script.ttf | Dancing Script Bold | 2.001 | https://github.com/googlefonts/DancingScript |
| p_oswald.ttf | Oswald Bold | 4.103 | https://github.com/googlefonts/OswaldFont |

Asset names must not contain `medium`, `italic`, `mono`, `mw_bold` or `rbold`:
AndroidUtilities.getTypeface() matches those substrings for the system-font
option and font weight.
