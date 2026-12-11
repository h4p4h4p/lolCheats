# Changelog

## 0.4-beta

- Added an Alt Manager button to the main menu, with offline accounts and Microsoft device-code login.
- Split the module list out of the HUD as the new Array List module, with its own toggle, filters, position and scale.
- Switched the client UI font to Inter Medium, with a cached glyph atlas and a Minecraft-font fallback.
- Added DelayRemovers with No Click Delay and No Jump Delay toggles; the old NoClickDelay module is retired.
- Added MotionBlur, a Brutality-style blend of the previous world frame before the HUD.
- Recoded MoveFix to Brutality's movement correction with Only When Rotating; its Mode setting is gone.
- Removed the Notifications module; Flight status text prints to chat again.
- KillAura's silent aim now returns to the camera through the rotation smoothing instead of snapping back.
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
