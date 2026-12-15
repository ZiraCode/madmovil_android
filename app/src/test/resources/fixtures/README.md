# Fixtures

Real answers of api.madmovil.es captured with `tools/capture-fixtures.ps1`,
plus `synthetic_*` files written by hand from the server types
(`madmovil_server/src/types/crtm-data.ts`) for states that real captures do
not always show (Cercanías delays, platforms, cancellations and extra trains;
a metro station without timetables; a stop degraded to the timetable, copied
from a real capture of 09103 on 2026-12-12). Tests on real captures only assert
invariants, so the files can be captured again at any time.

`crtm_schedule_07301_date` asks for tomorrow's whole day; `search_*`,
`*_nearby_*` and the line files feed M3 and M4. The Cercanías synthetic file
uses the routeIds of /crtm/lines (`10T_C3`).

Metro (2026-12-14): `crtm_arrivals_4_12` was captured while the metro board
came from the CRTM widget (no platforms); `crtm_arrivals_4_12_metro` comes from
the official Metro displays (`realtime.source` = `metro-teleindicadores`,
`platform` on each row, L3 with `routeId` and `dir` null).
`crtm_line_detail_metro_1` has `noSchedule` as an object and
`crtm_line_timetable_metro_1` carries `indicativeFreq`.

Prices (2026-12-14): `fares` is GET /fares, the price sheet the server
transcribes from the official gazette (80 tickets, the 2027 Metro zone A
change in `upcoming`). Tests check its invariants and that every product maps.
