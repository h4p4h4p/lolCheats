# Changelog

## 0.4-beta

- Added Lucida Console as the client UI font, with a cached glyph atlas and a Minecraft-font fallback.
- Added the Theme section with a preview plate for the future `theme.png` artwork.
- Replaced TargetHUD with TargetInfo: KillAura target, 400 ms hold, 400 ms fade, Modern and Legacy modes, W/L status, smoothed health and optional traditional health color.
- Added per-element HUD scaling. Drag the bottom-right corner in the HUD editor; scale is saved per element.
- Added AutoBlock's optional random C09 slot swap before the Hypixel C07 packet.
- Ported Flight Rewound from LiquidBounce.

## 0.3

- Renamed Criticals' `Visual` mode to `Fake`; the old mode index is preserved.
- Restored the ChestStealer blacklist with category filters and healing-item precedence.
- Added ChestStealer's LB-style `Aura` group for automatically opening nearby chests.
- Added configurable Criticals critical/magic particle counts with an opt-in Visuals toggle.
- Added the combined Criticals packet modes with C02-ordered fall packets.
- Added a native `Aura` interaction path with silent rotations, retry handling, and double-chest tracking; no rendering is added.
- Releases now use a new immutable version tag per build; `v0.2-beta` is left in place.

## 0.2

- Added the draggable HUD, searchable ClickGUI, grouped settings, range sliders, and select menus.
- Added Timer, NoFall, Scoreboard, FakeLag, Disabler, and Freecam.
- Ported LiquidBounce 0.43.0 behavior for Timer, Reach, ChestStealer, NoFall, and NoSlowdown.

## 0.1

- Initial TwoCrit release with the combat, movement, player, render, and HUD modules.
