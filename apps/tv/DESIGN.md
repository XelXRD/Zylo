---
name: Zylo for Android TV
description: One interface. Your entire media world.
colors:
  zylo-red: "#BD1422"
  zylo-red-focus: "#D41A29"
  screening-room: "#101114"
  house-dark: "#191A1E"
  seat-graphite: "#222329"
  raised-graphite: "#292A31"
  focus-graphite: "#3A3B45"
  hairline: "#34353D"
  screen-white: "#F5F5F5"
  aisle-grey: "#A4A5AB"
  dim-grey: "#7F8088"
  success: "#36B37E"
  warning: "#E5A83B"
  error: "#E05252"
  info: "#5799DB"
typography:
  display-large:
    fontFamily: "Inter Display"
    fontSize: "38sp"
    fontWeight: 700
    lineHeight: 1.05
    letterSpacing: "-0.025em"
  display-medium:
    fontFamily: "Inter Display"
    fontSize: "32sp"
    fontWeight: 700
    lineHeight: 1.08
    letterSpacing: "-0.022em"
  display-small:
    fontFamily: "Inter Display"
    fontSize: "26sp"
    fontWeight: 600
    lineHeight: 1.12
    letterSpacing: "-0.018em"
  headline-small:
    fontFamily: "Inter Display"
    fontSize: "20sp"
    fontWeight: 600
    lineHeight: 1.2
    letterSpacing: "-0.012em"
  title-large:
    fontFamily: "Inter"
    fontSize: "17sp"
    fontWeight: 600
    lineHeight: 1.25
    letterSpacing: "-0.006em"
  title-medium:
    fontFamily: "Inter"
    fontSize: "15sp"
    fontWeight: 600
    lineHeight: 1.3
    letterSpacing: "-0.003em"
  title-small:
    fontFamily: "Inter"
    fontSize: "14sp"
    fontWeight: 500
    lineHeight: 1.3
    letterSpacing: "0em"
  body-large:
    fontFamily: "Inter"
    fontSize: "15sp"
    fontWeight: 400
    lineHeight: 1.5
    letterSpacing: "0em"
  body-medium:
    fontFamily: "Inter"
    fontSize: "14sp"
    fontWeight: 400
    lineHeight: 1.5
    letterSpacing: "0em"
  body-small:
    fontFamily: "Inter"
    fontSize: "12.5sp"
    fontWeight: 400
    lineHeight: 1.45
    letterSpacing: "0.004em"
  label-large:
    fontFamily: "Inter"
    fontSize: "13.5sp"
    fontWeight: 500
    lineHeight: 1.25
    letterSpacing: "0.006em"
  label-medium:
    fontFamily: "Inter"
    fontSize: "12sp"
    fontWeight: 500
    lineHeight: 1.25
    letterSpacing: "0.01em"
  label-small:
    fontFamily: "Inter"
    fontSize: "11sp"
    fontWeight: 500
    lineHeight: 1.25
    letterSpacing: "0.015em"
rounded:
  small: "6dp"
  medium: "10dp"
  large: "14dp"
spacing:
  row-gap: "14dp"
  section: "16dp"
  grid-gap: "18dp"
  overscan: "48dp"
components:
  button-primary:
    backgroundColor: "{colors.zylo-red}"
    textColor: "#FFFFFF"
    typography: "{typography.label-large}"
    rounded: "{rounded.small}"
    padding: "9dp 18dp"
  button-primary-focused:
    backgroundColor: "{colors.zylo-red-focus}"
    textColor: "#FFFFFF"
  button-secondary:
    backgroundColor: "rgba(255,255,255,0.12)"
    textColor: "{colors.screen-white}"
    typography: "{typography.label-large}"
    rounded: "{rounded.small}"
    padding: "9dp 18dp"
  button-secondary-focused:
    backgroundColor: "{colors.screen-white}"
    textColor: "{colors.screening-room}"
  poster-card:
    backgroundColor: "{colors.seat-graphite}"
    rounded: "{rounded.medium}"
    width: "124dp"
    height: "186dp"
  poster-card-row:
    backgroundColor: "{colors.seat-graphite}"
    rounded: "{rounded.medium}"
    width: "133dp"
    height: "200dp"
  preview-card-expanded:
    backgroundColor: "{colors.seat-graphite}"
    rounded: "{rounded.medium}"
    width: "356dp"
    height: "200dp"
  list-surface:
    backgroundColor: "transparent"
    textColor: "{colors.aisle-grey}"
    rounded: "{rounded.small}"
  list-surface-focused:
    backgroundColor: "{colors.focus-graphite}"
    textColor: "{colors.screen-white}"
  nav-item:
    backgroundColor: "transparent"
    textColor: "{colors.aisle-grey}"
    typography: "{typography.label-large}"
    rounded: "{rounded.small}"
    padding: "6dp 12dp"
  nav-item-focused:
    backgroundColor: "{colors.screen-white}"
    textColor: "{colors.screening-room}"
  search-field:
    backgroundColor: "{colors.seat-graphite}"
    textColor: "{colors.screen-white}"
    rounded: "{rounded.medium}"
    height: "52dp"
    padding: "0 16dp"
  status-chip:
    rounded: "{rounded.small}"
    typography: "{typography.label-medium}"
    padding: "4dp 9dp"
---

# Design System: Zylo for Android TV

<!-- impeccable:design-map -->
Name: Zylo for Android TV
Colors: primary: zylo-red #BD1422; neutral: screening-room #101114; status: success #36B37E; primary: zylo-red-focus #D41A29; neutral: house-dark #191A1E; neutral: seat-graphite #222329 (+9 more in the sidecar)
Fonts: Inter Display (display-large, display-medium, display-small, headline-small); Inter (title-large, title-medium, title-small, body-large, body-medium, body-small, label-large, label-medium, label-small)
Spacing: row-gap 14dp, section 16dp, grid-gap 18dp, overscan 48dp
Radius: small 6dp, medium 10dp, large 14dp
North Star: "The Lights-Down Cinema"
Rules:
- The Exit Sign Rule. Zylo red is rare and fixed in place: primary Play-type buttons, progress, the active-section tick and selection tints.
- The Artwork Is the Colour Rule. The UI adds no hues of its own beyond red and status.
- The Tracking Follows Size Rule. Large type tightens (down to −2.5% at 38sp), and small labels open slightly (up to +1.5% at 11sp).
- The Title Logo First Rule. When fanart.tv or TMDB has a title logo, show it in place of the typeset title on heroes and preview cards.
- The Flat at Rest Rule. Surfaces are flat until focused.
- The Scrim, Not the Box Rule. Text over artwork sits on a gradient into Screening Room or black (hero: horizontal 92% → 55% → clear at 75%, plus a vertical fade to solid; preview cards: clear at 35% → 90% black).
Elevation:
- Focus lift: Glow(black 90%, 18dp)
Don't:
- Don't use Zylo Red as a background, card fill, headline colour or decoration (the Exit Sign Rule).
- Don't fill a focused surface with white when the text inside is white.
- Don't add drop shadows to resting surfaces.
- Don't introduce new UI hues.
- Don't use shimmer on loading states.
- Don't animate a card shrinking inside a scrolling row, or let any UI motion run past 300ms.
- Don't use emoji or Unicode symbols as icons.
- Don't use Android's stock dialogs or toasts; they bring Roboto, pill buttons and an orange focus ring into the room.
- Don't let YouTube's own interface (title, channel badge, share, suggestions, captions) appear anywhere in Zylo.
- Don't redraw or recolour the Zylo mark and wordmark.
Do:
- Do keep every screen on Screening Room (`#101114`) and step up through the graphite surfaces for depth.
- (+8 more)
Map: tools/intro_sound.py
Full: .impeccable/design-full.md (read a section when you need its detail)
