# Captures real API responses from api.madmovil.es as JSON fixtures for the
# JVM contract tests (app/src/test/resources/fixtures). One request per
# second, far below the 60 requests/minute limit of each route group.
#
# Usage (from the project root):  .\tools\capture-fixtures.ps1
$ErrorActionPreference = 'Stop'
$base = 'https://api.madmovil.es'
$out = Join-Path $PSScriptRoot '..\app\src\test\resources\fixtures'
New-Item -ItemType Directory -Force $out | Out-Null
$userAgent = 'MadMovil-Android/1.0 (fixtures)'

# file name -> path (one case per kind of stop and line). Run it in the
# daytime: at night Cercanias has no trains and boards come back empty.
$tomorrow = (Get-Date).AddDays(1).ToString('yyyy-MM-dd')
$cases = [ordered]@{
    # M1: arrivals boards
    'emt_arrivals_62'            = '/stops/arrivals/62'
    'emt_arrivals_not_found'     = '/stops/arrivals/999999'
    'crtm_arrivals_07301'        = '/crtm/stops/arrivals/07301'
    'crtm_arrivals_09103'        = '/crtm/stops/arrivals/09103'
    'crtm_arrivals_10_1'         = '/crtm/stops/arrivals/10_1'
    'crtm_arrivals_4_12'         = '/crtm/stops/arrivals/4_12'
    'crtm_arrivals_r_18000'      = '/crtm/stops/arrivals/r_18000'
    'crtm_arrivals_r_60200'      = '/crtm/stops/arrivals/r_60200'
    'crtm_arrivals_not_found'    = '/crtm/stops/arrivals/00000'
    # M2: stop detail, timetable, transfers, line colours
    'emt_detail_62'              = '/stops/detail/62'
    'crtm_schedule_07301'        = '/crtm/stops/schedule/07301'
    'crtm_schedule_07301_date'   = "/crtm/stops/schedule/07301?date=$tomorrow"
    'crtm_schedule_4_12'         = '/crtm/stops/schedule/4_12'
    'connections_emt_62'         = '/connections/emt/62'
    'connections_crtm_10_1'      = '/connections/crtm/10_1'
    'emt_lines'                  = '/lines'
    'crtm_lines'                 = '/crtm/lines'
    # M3: search and nearby
    'search_sol'                 = '/search?q=sol'
    'search_1'                   = '/search?q=1'
    'search_62'                  = '/search?q=62'
    'emt_nearby_sol'             = '/stops/nearby?lat=40.4172&lon=-3.7038&radius=400'
    'crtm_nearby_sol'            = '/crtm/stops/nearby?lat=40.4172&lon=-3.7038&radius=400'
    # M4: lines
    'emt_line_timetable_1'       = '/lines/timetable/1'
    'emt_line_route_1'           = '/lines/route/1'
    'emt_line_incidents_all'     = '/lines/incidents/all'
    'crtm_line_detail_C3'        = '/crtm/lines/detail/C3'
    'crtm_line_timetable_ML1'    = '/crtm/lines/timetable/ML1'
    'crtm_line_incidents_all'    = '/crtm/lines/incidents/all'
    # M4: route maps (EMT itinerary already in emt_line_route_1)
    'crtm_line_route_8_421'      = '/crtm/lines/route/8__421___'
    # Metro: official displays (platform) and approximate frequencies.
    # crtm_arrivals_4_12 is the same path: today both come from the displays.
    'crtm_arrivals_4_12_metro'   = '/crtm/stops/arrivals/4_12'
    'crtm_line_detail_metro_1'   = '/crtm/lines/detail/4__1___'
    'crtm_line_timetable_metro_1' = '/crtm/lines/timetable/4__1___'
    # Ticket prices (request 7 to the server)
    'fares'                      = '/fares'
}

# curl.exe (Windows 10+) writes the raw bytes and keeps the body of error
# responses, which are fixtures too.
foreach ($name in $cases.Keys) {
    $file = Join-Path $out "$name.json"
    $code = curl.exe -s -A $userAgent -o $file -w '%{http_code}' ($base + $cases[$name])
    Write-Host "$name -> $code"
    Start-Sleep -Seconds 1
}
