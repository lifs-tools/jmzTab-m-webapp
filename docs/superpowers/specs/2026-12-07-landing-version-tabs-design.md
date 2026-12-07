# Landing page: one mzTab-M version tab for the form and the examples — Design

Status: short design (a small change), agreed 2026-12-07 (approach B).

## Intent

mzTab-M 2.1 is now validated on `-dev`, but the landing page hides it: the "Example files" card shows only the
files and mapping files of the server's default line (2.0), and with no file chosen the form offers only the 2.0
rules. 2.1 should be featured first, and 2.0 stay one click away.

## Goals, non-goals, anti-goals

- **Goal:** a version tab on the landing page, newest line first and selected by default, that switches the example
  files, the mapping files, and the rules (validation profiles) the form offers.
- **Goal:** the tab never contradicts what will be checked: once a file is chosen, the tab shows the line the file is
  validated as.
- **Non-goal:** choosing the version of a file that declares none (approach C). Such a file is still validated as the
  server's default line, as today; both 2.0 and 2.1 require `mzTab-version`, so only broken files are affected.
- **Non-goal:** server or API changes, and changes to the Examples page (it keeps its own All / 2.0 / 2.1 filter).
- **Anti-goal:** switching the tab loses the chosen file, the level, the max. messages or a custom mapping file.
- **Anti-goal:** a tab for a line no validator serves (production runs 2.0 only).

## Approaches

- **A. Tabs on the Example files card only.** Smallest, but the form still offers 2.0 rules with no file chosen, so
  the card and the form can disagree.
- **B. One version tab above the form and the card (chosen).** The tab sets the line for the whole page; a chosen
  file's line wins and moves the tab. Frontend only; reuses the Examples page's line logic.
- **C. B, plus the tab sets the line of a file that declares none.** Needs a new server parameter; helps only files
  that are invalid anyway. Not built.

## Design (B)

- **Lines shown:** the lines with an available engine (`app-info.engines[].available`), newest first, as the Examples
  page computes them (`compareLinesNewestFirst`). On `-dev`: `mzTab-M 2.1`, `mzTab-M 2.0`. **With fewer than two
  lines there is no tab bar** (production today); the page then behaves as now. [my call]
- **Selected line:** the newest available line on load (2.1 on `-dev`). Until app info has loaded, no tab bar is shown
  and the page uses the default line, as today. [my call]
- **One page-level state:** the landing page owns the selected line. The tab bar sits above the two columns and
  changes only that value; the form and the card are not re-created, so the chosen file and the options stay.
  Use a Material tab header without per-tab content (`mat-tab-nav-bar` with a `mat-tab-nav-panel`), not a
  `mat-tab-group` with one panel per tab. [my call]
- **The form:** its line with no file chosen is the selected line, instead of the server's default line. The rules
  list and its default (`defaultProfileFor(line)`) follow it. Once a file is chosen, the line is the one it is
  validated as (`activeLine`: its declared line, else the server's default), and the page moves the tab to it when
  that line has a tab. Removing the file leaves the tab where it is.
- **The Example files card:** shows the selected line's example files (still at most 6) and its mapping files: the
  validation-profile catalog entries of that line (download link `rest/v2/validation-profiles/{id}/{version}/mapping`,
  as on the Examples page), then the external mapping files (`section === 'mapping'`) of that line. So 2.1 lists
  its default rules file; 2.0 lists its default rules and the three external XMLs. The card's title names the line
  ("Example files · mzTab-M 2.1"). Its "All examples" link stays. [my call]
- **Validate on an example:** unchanged; the example's own version is used, and the tab already matches it.
- **Accessibility:** the tab bar has an accessible name ("mzTab-M version"); keyboard and screen-reader behaviour come
  from Material's tab nav bar.

## Testing

- Component specs: the lines and their order from app info; no tab bar with one line or before app info; the default
  tab; switching changes the card's lists and the form's rules without losing the chosen file; a chosen file of the
  other line moves the tab; a file with no version moves the tab to the server's default line.
- e2e (`frontend/e2e`): on the dev stack with both engines, the 2.1 tab is selected, its examples are listed, and
  switching to 2.0 lists the 2.0 files and mapping files. With the 2.1 engine down (`@engine-down`), no tab bar.

## Left to the builder

The exact template structure and styles, the names of inputs and signals, and how the form reports its active line
to the page (an output or a shared signal).
