"""OSRM 도로 형상과 첨부 GPS의 선택 구간을 시연 DB의 임시 CSV로 생성한다."""

import argparse
import csv
import hashlib
import json
import math
import time
from collections import Counter
from datetime import datetime
from pathlib import Path
from urllib.request import Request, urlopen


# 시연 시설은 아래의 합성 후보 위치 주변 도로에 배치한다.
REGIONS = [
    ("서울특별시 강서구", "126.80,37.56;126.83,37.58;126.86,37.58"),
    ("부산광역시 강서구", "128.87,35.10;128.91,35.14;128.93,35.18"),
    ("대구광역시 달성군", "128.43,35.77;128.41,35.73;128.44,35.69"),
    ("인천광역시 강화군", "126.47,37.71;126.45,37.68;126.49,37.64"),
    ("광주광역시 광산구", "126.76,35.18;126.73,35.15;126.69,35.14"),
    ("대전광역시 유성구", "127.34,36.43;127.32,36.40;127.30,36.37"),
    ("울산광역시 울주군", "129.14,35.56;129.16,35.52;129.19,35.48"),
    ("세종특별자치시", "127.25,36.59;127.28,36.56;127.26,36.52"),
    ("경기도 화성시", "126.88,37.20;126.91,37.16;126.95,37.12"),
    ("강원특별자치도 횡성군", "127.98,37.49;128.01,37.47;128.07,37.46"),
    ("충청북도 진천군", "127.42,36.88;127.45,36.92;127.49,36.95"),
    ("충청남도 홍성군", "126.66,36.60;126.65,36.56;126.69,36.52"),
    ("전북특별자치도 김제시", "126.88,35.80;126.91,35.83;126.95,35.84"),
    ("전라남도 나주시", "126.70,35.03;126.72,34.99;126.78,34.97"),
    ("경상북도 영천시", "128.94,35.97;128.97,35.99;129.02,36.01"),
    ("경상남도 김해시", "128.74,35.28;128.78,35.27;128.82,35.24"),
    ("제주특별자치도 제주시", "126.36,33.46;126.42,33.45;126.47,33.47"),
]


def load_road(coordinates: str, directory: Path, region_no: int, public: bool = False) -> dict:
    fingerprint = hashlib.sha256(coordinates.encode()).hexdigest()[:12]
    cache = directory / (f"public-road-{region_no:02d}-{fingerprint}.json" if public else f"road-{region_no:02d}.json")
    if cache.exists():
        return json.loads(cache.read_text(encoding="utf-8"))
    url = (
        "https://router.project-osrm.org/route/v1/driving/" + coordinates
        + "?overview=full&geometries=geojson&annotations=duration,distance"
    )
    for attempt in range(3):
        try:
            request = Request(url, headers={"User-Agent": "BIONEX-local-demo-route-generator/1.0"})
            with urlopen(request, timeout=30) as response:
                result = json.load(response)
            if result["code"] != "Ok":
                raise ValueError(result["code"])
            cache.write_text(json.dumps(result), encoding="utf-8")
            time.sleep(1)
            return result
        except (OSError, ValueError, KeyError):
            if attempt == 2:
                raise
            time.sleep(2 ** attempt)
    raise RuntimeError("도로 경로 조회 실패")


def road_rows(region_no: int, region: str, road: dict) -> tuple[list, list]:
    route = road["routes"][0]
    coords = route["geometry"]["coordinates"]
    first_leg, second_leg = route["legs"]
    durations = first_leg["annotation"]["duration"] + second_leg["annotation"]["duration"]
    distances = first_leg["annotation"]["distance"] + second_leg["annotation"]["distance"]
    assert len(durations) == len(distances) == len(coords) - 1
    checkpoint = len(first_leg["annotation"]["duration"])
    assert 4 < checkpoint < len(coords) - 5

    points = [(region_no, 0, 0, coords[0][1], coords[0][0], 0)]
    elapsed = 0.0
    for index, (duration, distance) in enumerate(zip(durations, distances), start=1):
        elapsed += max(duration, 0.1)
        speed = min(distance / max(duration, 0.1) * 3.6, 120)
        points.append((region_no, index, round(elapsed, 3), coords[index][1], coords[index][0], round(speed, 2)))

    # 2개 거점, 통제초소, 농장, 사료공장, 축산시설을 도로의 실제 꼭짓점에 둔다.
    remaining = len(coords) - 1 - checkpoint
    indices = [0, checkpoint // 3, checkpoint, checkpoint + remaining // 3,
               checkpoint + remaining * 2 // 3, len(coords) - 1]
    sites = [(region_no, number, index, region, coords[index][1], coords[index][0])
             for number, index in enumerate(indices, start=1)]
    return points, sites


def distance_m(a: tuple[float, float], b: tuple[float, float]) -> float:
    lat_a, lon_a = map(math.radians, a)
    lat_b, lon_b = map(math.radians, b)
    diff = math.sin((lat_b - lat_a) / 2) ** 2 + math.cos(lat_a) * math.cos(lat_b) * math.sin((lon_b - lon_a) / 2) ** 2
    return 12_742_000 * math.asin(min(1, math.sqrt(diff)))


def actual_rows(path: Path) -> list:
    # 오차가 큰 정차 구간은 제외한다. 분 단위 CSV의 동일 분 내 순서는 원본 행 순서로 복원한다.
    start = datetime(2026, 12, 18, 7, 31)
    end = datetime(2026, 12, 18, 7, 42)
    with path.open(encoding="utf-8-sig", newline="") as stream:
        rows = [(datetime.strptime(row["time"], "%Y-%m-%d %H:%M"), row) for row in csv.DictReader(stream)]
    rows = [(recorded, row) for recorded, row in rows if start <= recorded < end]
    counts = Counter(recorded for recorded, _ in rows)
    offsets = Counter()
    result = []
    for recorded, row in rows:
        offsets[recorded] += 1
        elapsed = (recorded - start).total_seconds() + 60 * (offsets[recorded] - 1) / counts[recorded]
        lat, lon, accuracy, speed = map(float, (row["latitude"], row["longitude"], row["accuracy"], row["speed_kmh"]))
        if not (0 <= accuracy <= 25 and 0 <= speed <= 150 and -90 <= lat <= 90 and -180 <= lon <= 180):
            continue
        if result:
            previous = result[-1]
            displacement = distance_m((previous[3], previous[4]), (lat, lon))
            if displacement > max(80, (elapsed - previous[2]) * 55):
                continue
        result.append((0, len(result), elapsed, lat, lon, speed))
    assert len(result) >= 20, "선별된 실제 GPS 기록이 부족합니다."
    first_elapsed = result[0][2]
    return [(region, index, round(elapsed - first_elapsed, 3), lat, lon, speed)
            for region, index, elapsed, lat, lon, speed in result]


def public_facility_routes(directory: Path, catalog: Path) -> None:
    """기존 합성 시설 ID와 실제 공공시설을 매칭하고 새 도로 경로를 준비한다."""
    with catalog.open(encoding="utf-8-sig", newline="") as stream:
        public_rows = list(csv.DictReader(stream))
    with (directory / "demo-sites.csv").open(encoding="utf-8-sig", newline="") as stream:
        old_sites = list(csv.reader(stream))

    taken = set()
    mapped_sites, points = [], []
    for number, (region, _) in enumerate(REGIONS, start=1):
        sites = [row for row in old_sites if int(row[0]) == number]
        assert len(sites) == 6
        waypoints, keys = [], []
        for _, site_no, _, _, lat, lon in sites:
            location = (float(lat), float(lon))
            site = int(site_no)
            key = ""
            if site <= 3:
                facility_type = "DISINFECTION_HUB" if site <= 2 else "CHECKPOINT"
                candidates = [row for row in public_rows if row["facility_type"] == facility_type
                              and row["latitude"] and row["longitude"]
                              and (facility_type, row["mafra_key"]) not in taken]
                row = min(candidates, key=lambda item: distance_m(location, (float(item["latitude"]),
                                                                              float(item["longitude"]))))
                location = (float(row["latitude"]), float(row["longitude"]))
                key = row["mafra_key"]
                taken.add((facility_type, key))
            waypoints.append(location)
            keys.append(key)

        coordinates = ";".join(f"{lon},{lat}" for lat, lon in waypoints)
        result = load_road(coordinates, directory, number, public=True)
        route = result["routes"][0]
        coords = route["geometry"]["coordinates"]
        durations, distances, site_indices = [], [], [0]
        for leg in route["legs"]:
            durations.extend(leg["annotation"]["duration"])
            distances.extend(leg["annotation"]["distance"])
            site_indices.append(len(durations))
        assert len(durations) == len(distances) == len(coords) - 1 and len(site_indices) == len(sites)
        assert all(a < b for a, b in zip(site_indices, site_indices[1:]))
        elapsed = 0.0
        points.append((number, 0, 0, coords[0][1], coords[0][0], 0))
        for index, (duration, distance) in enumerate(zip(durations, distances), start=1):
            elapsed += max(duration, 0.1)
            speed = min(distance / max(duration, 0.1) * 3.6, 120)
            points.append((number, index, round(elapsed, 3), coords[index][1], coords[index][0], round(speed, 2)))
        for site_no, (point_no, key) in enumerate(zip(site_indices, keys), start=1):
            mapped_sites.append((number, site_no, point_no, region, key))
        print(f"{region}: {len(coords)} 도로 좌표, 공공시설 3곳 연결", flush=True)

    for filename, data in (("public-route-sites.csv", mapped_sites), ("public-route-points.csv", points)):
        with (directory / filename).open("w", encoding="utf-8", newline="") as stream:
            csv.writer(stream).writerows(data)


def daily_facility_routes(directory: Path, catalog: Path) -> None:
    """당일 안에 완주할 수 있는 실제 시설 경유 경로를 구성한다."""
    with catalog.open(encoding="utf-8-sig", newline="") as stream:
        rows = list(csv.DictReader(stream))
    hubs = [row for row in rows if row["facility_type"] == "DISINFECTION_HUB" and row["mafra_key"]]
    checkpoints = [row for row in rows if row["facility_type"] == "CHECKPOINT" and row["mafra_key"]]
    farms = [row for row in rows if row["facility_type"] == "LIVESTOCK_FACILITY"]

    def location(row: dict) -> tuple[float, float]:
        return float(row["latitude"]), float(row["longitude"])

    sites, points = [], []
    for number, (region, approximate) in enumerate(REGIONS, start=1):
        anchor_lon, anchor_lat = map(float, approximate.split(";")[1].split(","))
        anchor = (anchor_lat, anchor_lon)
        candidate_farms = sorted(farms, key=lambda row: distance_m(location(row), anchor))[:8]
        candidates = []
        for farm in candidate_farms:
            for checkpoint in sorted(checkpoints, key=lambda row: distance_m(location(farm), location(row)))[:8]:
                for hub in sorted(hubs, key=lambda row: distance_m(location(checkpoint), location(row)))[:6]:
                    cost = distance_m(location(hub), location(checkpoint)) + distance_m(location(checkpoint), location(farm))
                    cost += 0.65 * distance_m(location(farm), anchor) + (0 if hub["hub_admin_id"] else 1500)
                    candidates.append((cost, hub, checkpoint, farm))

        checked = set()
        for _, hub, checkpoint, farm in sorted(candidates, key=lambda item: item[0]):
            endpoints = (hub, checkpoint, farm)
            key = tuple(row["facility_id"] for row in endpoints)
            if key in checked:
                continue
            checked.add(key)
            coordinates = ";".join(f"{row['longitude']},{row['latitude']}" for row in endpoints)
            result = load_road(coordinates, directory, number + 100, public=True)
            route = result["routes"][0]
            durations = [value for leg in route["legs"] for value in leg["annotation"]["duration"]]
            distances = [value for leg in route["legs"] for value in leg["annotation"]["distance"]]
            coords = route["geometry"]["coordinates"]
            midpoint = len(route["legs"][0]["annotation"]["duration"])
            elapsed = sum(max(duration, 0.1) for duration in durations)
            if elapsed > 35 * 60 or midpoint < 2 or midpoint >= len(coords)-2:
                continue
            assert len(durations) == len(distances) == len(coords)-1
            assert all(distance_m(location(row), (coords[index][1], coords[index][0])) <= 250
                       for row, index in zip(endpoints, (0, midpoint, len(coords)-1)))
            sites.append((number, int(hub["facility_id"]), int(checkpoint["facility_id"]), int(farm["facility_id"]),
                          midpoint, len(coords)-1))
            points.append((number, 0, 0, coords[0][1], coords[0][0], 0))
            elapsed = 0.0
            for index, (duration, distance) in enumerate(zip(durations, distances), start=1):
                elapsed += max(duration, 0.1)
                speed = min(distance / max(duration, 0.1) * 3.6, 120)
                points.append((number, index, round(elapsed, 3), coords[index][1], coords[index][0], round(speed, 2)))
            print(f"{region}: {elapsed / 60:.1f}분, {len(coords)}개 도로 좌표", flush=True)
            break
        else:
            raise RuntimeError(f"{region}의 당일 운행을 구성하지 못했습니다.")

    for filename, data in (("daily-route-sites.csv", sites), ("daily-route-points.csv", points)):
        with (directory / filename).open("w", encoding="utf-8", newline="") as stream:
            csv.writer(stream).writerows(data)


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--gps-log", type=Path)
    parser.add_argument("--output", required=True, type=Path)
    parser.add_argument("--public-facilities", type=Path)
    parser.add_argument("--daily-facilities", type=Path)
    args = parser.parse_args()
    args.output.mkdir(parents=True, exist_ok=True)
    if args.daily_facilities:
        daily_facility_routes(args.output, args.daily_facilities)
        return
    if args.public_facilities:
        public_facility_routes(args.output, args.public_facilities)
        return
    if not args.gps_log:
        parser.error("--gps-log 또는 --public-facilities가 필요합니다.")
    sites, points = [], []
    for region_no, (region, coordinates) in enumerate(REGIONS, start=1):
        road = load_road(coordinates, args.output, region_no)
        road_points, road_sites = road_rows(region_no, region, road)
        sites.extend(road_sites)
        points.extend(road_points)
        print(f"{region}: {len(road_points)} 도로 좌표", flush=True)
    selected = actual_rows(args.gps_log)
    points.extend(selected)
    print(f"실측 GPS 선택 구간: {len(selected)} 좌표", flush=True)
    for filename, data in (("demo-sites.csv", sites), ("demo-points.csv", points)):
        with (args.output / filename).open("w", encoding="utf-8", newline="") as stream:
            csv.writer(stream).writerows(data)


if __name__ == "__main__":
    main()
