#!/usr/bin/env python3
"""Generate the second original vector-template catalog expansion."""

from __future__ import annotations

import argparse
import json
from pathlib import Path
from typing import Any
from xml.sax.saxutils import quoteattr


WHITE = "#FFFDF8"
PAPER_WHITE = "#FFFFFF"
INK = "#2D2A32"
PREVIEW_COLORS = (
    "#FF8A80",
    "#FFD180",
    "#FFFF8D",
    "#B9F6CA",
    "#A7FFEB",
    "#80D8FF",
    "#8C9EFF",
    "#B388FF",
    "#EA80FC",
    "#FF80AB",
)


def number(value: float) -> str:
    rounded = float(round(value, 1))
    return str(int(rounded)) if rounded.is_integer() else str(rounded)


def ellipse(cx: float, cy: float, rx: float, ry: float) -> str:
    k = 0.55228475
    return (
        f"M {number(cx - rx)} {number(cy)} "
        f"C {number(cx - rx)} {number(cy - ry * k)} "
        f"{number(cx - rx * k)} {number(cy - ry)} {number(cx)} {number(cy - ry)} "
        f"C {number(cx + rx * k)} {number(cy - ry)} "
        f"{number(cx + rx)} {number(cy - ry * k)} {number(cx + rx)} {number(cy)} "
        f"C {number(cx + rx)} {number(cy + ry * k)} "
        f"{number(cx + rx * k)} {number(cy + ry)} {number(cx)} {number(cy + ry)} "
        f"C {number(cx - rx * k)} {number(cy + ry)} "
        f"{number(cx - rx)} {number(cy + ry * k)} {number(cx - rx)} {number(cy)} Z"
    )


def rounded_rect(x: int, y: int, width: int, height: int, radius: int) -> str:
    right = x + width
    bottom = y + height
    return (
        f"M {x + radius} {y} H {right - radius} "
        f"Q {right} {y} {right} {y + radius} V {bottom - radius} "
        f"Q {right} {bottom} {right - radius} {bottom} H {x + radius} "
        f"Q {x} {bottom} {x} {bottom - radius} V {y + radius} "
        f"Q {x} {y} {x + radius} {y} Z"
    )


def polygon(*points: tuple[int, int]) -> str:
    commands = [f"M {points[0][0]} {points[0][1]}"]
    commands.extend(f"L {x} {y}" for x, y in points[1:])
    commands.append("Z")
    return " ".join(commands)


def compound(*paths: str) -> str:
    return " ".join(paths)


def region(region_id: str, path: str, color: str = WHITE) -> dict[str, Any]:
    return {"id": region_id, "path": path, "defaultColor": color}


def drawing(
    drawing_id: str,
    title: str,
    regions: list[dict[str, Any]],
    outlines: list[str],
) -> dict[str, Any]:
    return {
        "schemaVersion": 1,
        "contentVersion": 2,
        "id": drawing_id,
        "title": title,
        "viewBox": {"width": 2048, "height": 1536},
        "regions": regions,
        "outlines": outlines,
    }


def definitions() -> list[dict[str, Any]]:
    return [
        drawing(
            "smiling_crab",
            "Smiling Crab",
            [
                region("body", ellipse(1024, 850, 410, 300)),
                region("left_claw", "M 520 620 C 330 570 220 410 310 300 C 400 230 520 330 500 440 C 600 350 700 430 650 540 C 620 600 570 625 520 620 Z"),
                region("right_claw", "M 1528 620 C 1718 570 1828 410 1738 300 C 1648 230 1528 330 1548 440 C 1448 350 1348 430 1398 540 C 1428 600 1478 625 1528 620 Z"),
                region("legs", compound(
                    polygon((720, 1040), (560, 1250), (690, 1280), (820, 1090)),
                    polygon((860, 1110), (770, 1370), (910, 1370), (960, 1130)),
                    polygon((1328, 1040), (1488, 1250), (1358, 1280), (1228, 1090)),
                    polygon((1188, 1110), (1278, 1370), (1138, 1370), (1088, 1130)),
                )),
                region("eye_stalks", compound(rounded_rect(750, 430, 170, 300, 80), rounded_rect(1128, 430, 170, 300, 80))),
                region("eyes", compound(ellipse(835, 470, 90, 90), ellipse(1213, 470, 90, 90)), PAPER_WHITE),
                region("pupils", compound(ellipse(835, 485, 30, 38), ellipse(1213, 485, 30, 38)), INK),
                region("cheeks", compound(ellipse(760, 875, 65, 45), ellipse(1288, 875, 65, 45))),
                region("shell_star", polygon((1024, 575), (1070, 690), (1195, 700), (1095, 775), (1130, 900), (1024, 830), (918, 900), (953, 775), (853, 700), (978, 690))),
            ],
            [
                "M 820 940 C 900 1050 1148 1050 1228 940",
                "M 950 975 C 990 1005 1058 1005 1098 975",
                "M 610 720 C 470 680 390 720 330 810",
                "M 1438 720 C 1578 680 1658 720 1718 810",
            ],
        ),
        drawing(
            "seahorse_friend",
            "Seahorse Friend",
            [
                region("body", "M 1120 260 C 1370 240 1530 420 1450 610 C 1390 750 1240 760 1200 900 C 1160 1040 1320 1110 1350 1240 C 1385 1390 1200 1470 1070 1390 C 980 1335 1010 1210 1115 1200 C 1190 1190 1200 1260 1150 1290 C 1230 1315 1280 1245 1220 1180 C 1110 1060 920 1020 900 820 C 885 650 970 550 1030 475 C 1090 400 1050 315 1120 260 Z"),
                region("snout", "M 1110 350 C 930 300 760 320 690 410 C 770 500 950 500 1110 440 Z"),
                region("belly", "M 1050 500 C 1170 470 1285 555 1270 690 C 1255 830 1135 900 995 850 C 920 770 955 590 1050 500 Z"),
                region("back_fin", "M 1320 560 C 1510 520 1600 630 1500 720 C 1620 780 1560 920 1380 880 C 1430 760 1400 650 1320 560 Z"),
                region("crown_fin", "M 1150 270 L 1090 100 L 1210 190 L 1280 70 L 1320 245 Z"),
                region("eye", ellipse(1190, 385, 70, 70), PAPER_WHITE),
                region("pupil", ellipse(1210, 395, 24, 30), INK),
                region("bubbles", compound(ellipse(550, 310, 65, 65), ellipse(390, 520, 45, 45), ellipse(520, 720, 35, 35)), PAPER_WHITE),
                region("seaweed", compound(
                    "M 220 1450 C 180 1220 230 1050 340 900 C 300 1120 390 1250 370 1450 Z",
                    "M 430 1450 C 520 1230 500 1060 430 930 C 600 1090 650 1260 590 1450 Z",
                    "M 1590 1450 C 1520 1210 1600 1030 1760 930 C 1660 1120 1770 1300 1740 1450 Z",
                )),
            ],
            [
                "M 760 410 C 840 430 900 430 980 410",
                "M 1090 710 C 1140 750 1195 750 1235 700",
                "M 1060 955 C 1110 1010 1180 1030 1240 1040",
                "M 1320 320 C 1380 360 1400 420 1380 480",
            ],
        ),
        drawing(
            "playful_puppy",
            "Playful Puppy",
            [
                region("body", ellipse(1040, 1020, 430, 360)),
                region("head", ellipse(920, 570, 390, 350)),
                region("left_ear", "M 620 390 C 420 250 300 430 390 670 C 450 820 620 760 720 620 Z"),
                region("right_ear", "M 1160 350 C 1360 200 1510 390 1420 650 C 1370 780 1190 720 1120 590 Z"),
                region("muzzle", ellipse(900, 670, 230, 150), PAPER_WHITE),
                region("nose", ellipse(900, 605, 75, 55), INK),
                region("eyes", compound(ellipse(750, 500, 45, 58), ellipse(1080, 500, 45, 58)), INK),
                region("collar", "M 700 790 C 870 860 1080 840 1210 740 L 1260 850 C 1080 970 820 980 640 890 Z"),
                region("tag", ellipse(950, 910, 70, 80)),
                region("belly_patch", ellipse(1050, 1110, 240, 210), PAPER_WHITE),
                region("tail", "M 1430 940 C 1630 790 1710 570 1610 480 C 1530 420 1480 520 1530 600 C 1580 690 1480 760 1340 800 Z"),
                region("ball", ellipse(420, 1240, 210, 210)),
            ],
            [
                "M 830 710 C 875 770 950 770 1000 710",
                "M 840 660 L 960 660",
                "M 315 1160 C 390 1210 450 1280 490 1360",
                "M 350 1070 C 470 1120 560 1210 600 1310",
            ],
        ),
        drawing(
            "sleepy_owl",
            "Sleepy Owl",
            [
                region("body", "M 1024 250 C 1370 250 1580 540 1510 930 C 1460 1230 1250 1390 1024 1390 C 798 1390 588 1230 538 930 C 468 540 678 250 1024 250 Z"),
                region("left_wing", "M 640 700 C 420 850 490 1190 770 1270 C 850 1070 850 860 790 670 Z"),
                region("right_wing", "M 1408 700 C 1628 850 1558 1190 1278 1270 C 1198 1070 1198 860 1258 670 Z"),
                region("face_discs", compound(ellipse(820, 600, 260, 250), ellipse(1228, 600, 260, 250)), PAPER_WHITE),
                region("closed_eyes", compound(
                    "M 690 590 C 760 520 870 520 940 590 C 860 650 770 650 690 590 Z",
                    "M 1108 590 C 1178 520 1288 520 1358 590 C 1278 650 1188 650 1108 590 Z",
                ), INK),
                region("beak", polygon((1024, 650), (1130, 780), (1024, 850), (918, 780))),
                region("belly", ellipse(1024, 1050, 260, 250)),
                region("feet", compound(ellipse(820, 1350, 120, 55), ellipse(1228, 1350, 120, 55))),
                region("branch", rounded_rect(300, 1360, 1448, 90, 45)),
                region("moon", "M 1720 180 C 1570 260 1560 470 1720 570 C 1510 590 1380 410 1440 230 C 1490 90 1620 40 1720 180 Z"),
            ],
            [
                "M 770 1000 C 850 1080 920 1120 1024 1130",
                "M 1278 1000 C 1198 1080 1128 1120 1024 1130",
                "M 760 690 L 700 720 M 1288 690 L 1348 720",
            ],
        ),
        drawing(
            "cheerful_astronaut",
            "Cheerful Astronaut",
            [
                region("backpack", rounded_rect(520, 500, 300, 650, 80)),
                region("helmet", ellipse(1060, 450, 410, 380)),
                region("visor", ellipse(1060, 455, 315, 275), PAPER_WHITE),
                region("face", ellipse(1060, 480, 240, 210)),
                region("suit", "M 760 770 C 900 700 1220 700 1360 790 L 1430 1190 C 1280 1310 840 1310 690 1190 Z"),
                region("control_panel", rounded_rect(875, 830, 370, 230, 45), PAPER_WHITE),
                region("panel_buttons", compound(ellipse(960, 910, 35, 35), ellipse(1060, 910, 35, 35), ellipse(1160, 910, 35, 35))),
                region("arms", compound(
                    "M 760 810 C 600 800 450 910 380 1080 C 350 1170 450 1230 520 1160 L 820 940 Z",
                    "M 1360 820 C 1510 760 1680 830 1770 980 C 1820 1060 1740 1140 1660 1090 L 1290 950 Z",
                )),
                region("gloves", compound(ellipse(405, 1140, 115, 110), ellipse(1740, 1080, 115, 110)), PAPER_WHITE),
                region("legs", compound(
                    polygon((800, 1200), (1020, 1200), (960, 1450), (700, 1450)),
                    polygon((1100, 1200), (1320, 1200), (1420, 1450), (1160, 1450)),
                )),
                region("boots", compound(rounded_rect(610, 1390, 370, 110, 50), rounded_rect(1140, 1390, 370, 110, 50))),
                region("eyes", compound(ellipse(965, 450, 32, 42), ellipse(1155, 450, 32, 42)), INK),
                region("planet_patch", "M 1280 850 C 1350 810 1430 850 1430 920 C 1430 990 1350 1030 1280 990 C 1210 950 1210 890 1280 850 Z"),
            ],
            [
                "M 970 570 C 1020 640 1110 640 1160 570",
                "M 875 970 H 1245",
                "M 1000 350 C 1040 320 1080 320 1120 350",
                "M 250 300 L 360 330 L 400 440 L 290 400 Z",
            ],
        ),
        drawing(
            "little_ufo",
            "Little UFO",
            [
                region("light_beam", polygon((760, 820), (1288, 820), (1600, 1450), (448, 1450))),
                region("dome", "M 650 650 C 690 310 870 160 1024 160 C 1178 160 1358 310 1398 650 Z", PAPER_WHITE),
                region("alien_head", ellipse(1024, 440, 220, 190)),
                region("alien_eyes", compound(ellipse(935, 420, 42, 58), ellipse(1113, 420, 42, 58)), INK),
                region("saucer", "M 300 700 C 480 590 760 560 1024 570 C 1288 560 1568 590 1748 700 C 1700 930 1420 1040 1024 1040 C 628 1040 348 930 300 700 Z"),
                region("rim", "M 360 720 C 700 820 1348 820 1688 720 C 1620 900 1360 970 1024 970 C 688 970 428 900 360 720 Z", PAPER_WHITE),
                region("lights", compound(ellipse(580, 820, 65, 65), ellipse(820, 900, 65, 65), ellipse(1228, 900, 65, 65), ellipse(1468, 820, 65, 65))),
                region("antenna", compound(rounded_rect(990, 50, 68, 170, 30), ellipse(1024, 65, 70, 70))),
                region("stars", compound(
                    polygon((260, 250), (290, 330), (375, 335), (310, 385), (335, 470), (260, 420), (185, 470), (210, 385), (145, 335), (230, 330)),
                    polygon((1720, 300), (1750, 370), (1825, 375), (1768, 420), (1790, 490), (1720, 450), (1650, 490), (1672, 420), (1615, 375), (1690, 370)),
                )),
            ],
            [
                "M 950 520 C 990 555 1058 555 1098 520",
                "M 700 690 C 900 650 1148 650 1348 690",
                "M 720 1160 H 1328 M 650 1300 H 1398",
            ],
        ),
        drawing(
            "flying_pterosaur",
            "Flying Pterosaur",
            [
                region("left_wing", "M 930 650 C 700 380 420 170 130 220 C 350 430 400 720 310 1020 C 560 880 760 850 1010 900 Z"),
                region("right_wing", "M 1120 650 C 1350 380 1630 170 1920 220 C 1700 430 1650 720 1740 1020 C 1490 880 1290 850 1040 900 Z"),
                region("body", "M 900 570 C 1080 500 1260 610 1270 800 C 1280 1010 1130 1230 970 1320 C 930 1120 840 930 780 780 C 730 660 800 600 900 570 Z"),
                region("head", ellipse(1050, 420, 260, 210)),
                region("beak", polygon((850, 380), (430, 500), (875, 560), (1010, 480))),
                region("crest", polygon((1120, 250), (1470, 120), (1290, 430))),
                region("eye", ellipse(1010, 385, 55, 55), PAPER_WHITE),
                region("pupil", ellipse(1020, 395, 20, 25), INK),
                region("feet", compound(
                    "M 900 1190 L 760 1390 L 840 1400 L 940 1260 Z",
                    "M 1080 1190 L 1190 1400 L 1270 1390 L 1140 1240 Z",
                )),
                region("clouds", compound(
                    "M 160 1210 C 160 1090 280 1040 360 1120 C 440 1010 620 1080 600 1220 C 520 1320 250 1320 160 1210 Z",
                    "M 1450 1250 C 1430 1120 1580 1060 1660 1150 C 1750 1050 1920 1130 1890 1270 C 1800 1360 1530 1360 1450 1250 Z",
                ), PAPER_WHITE),
            ],
            [
                "M 900 700 C 980 760 1080 770 1180 720",
                "M 620 500 C 730 520 800 530 870 520",
                "M 1020 510 C 1060 545 1110 545 1150 510",
            ],
        ),
        drawing(
            "spiky_stegosaurus",
            "Spiky Stegosaurus",
            [
                region("body", "M 500 780 C 620 500 980 430 1340 560 C 1570 650 1660 880 1510 1070 C 1320 1280 720 1270 510 1080 C 400 980 410 860 500 780 Z"),
                region("head", ellipse(420, 860, 260, 220)),
                region("tail", "M 1460 690 C 1700 560 1870 420 1990 250 C 1970 520 1820 780 1530 930 Z"),
                region("plates", compound(
                    polygon((650, 610), (690, 260), (860, 540)),
                    polygon((850, 520), (970, 170), (1080, 520)),
                    polygon((1060, 520), (1250, 230), (1290, 590)),
                    polygon((1280, 580), (1490, 380), (1450, 700)),
                )),
                region("legs", compound(
                    rounded_rect(560, 1050, 250, 380, 90),
                    rounded_rect(900, 1080, 250, 350, 90),
                    rounded_rect(1260, 1030, 250, 400, 90),
                )),
                region("feet", compound(ellipse(660, 1400, 175, 65), ellipse(1020, 1400, 175, 65), ellipse(1380, 1400, 175, 65))),
                region("eye", ellipse(350, 810, 42, 52), INK),
                region("spots", compound(ellipse(760, 820, 90, 65), ellipse(1030, 720, 75, 60), ellipse(1300, 830, 95, 70))),
                region("tail_spikes", compound(polygon((1800, 540), (1940, 610), (1800, 680)), polygon((1700, 650), (1850, 740), (1680, 780)))),
            ],
            [
                "M 270 930 C 330 990 430 990 490 930",
                "M 720 1160 V 1300 M 1080 1170 V 1310 M 1390 1140 V 1300",
            ],
        ),
        drawing(
            "garden_snail",
            "Garden Snail",
            [
                region("body", "M 330 1110 C 450 930 690 900 920 990 C 1120 1060 1360 1050 1590 980 C 1740 930 1860 1050 1800 1190 C 1700 1410 600 1420 300 1270 C 220 1230 240 1150 330 1110 Z"),
                region("shell", ellipse(1030, 770, 440, 410)),
                region("shell_center", ellipse(1030, 770, 210, 195)),
                region("head", ellipse(1640, 900, 230, 210)),
                region("eye_stalks", compound(
                    "M 1570 750 C 1510 590 1480 450 1530 340 L 1610 360 C 1590 500 1620 620 1660 760 Z",
                    "M 1720 760 C 1760 590 1810 450 1900 390 L 1960 450 C 1840 540 1810 650 1800 790 Z",
                )),
                region("eyes", compound(ellipse(1565, 335, 65, 65), ellipse(1930, 420, 65, 65)), PAPER_WHITE),
                region("pupils", compound(ellipse(1570, 340, 22, 28), ellipse(1935, 425, 22, 28)), INK),
                region("flower", compound(
                    ellipse(330, 400, 110, 170), ellipse(500, 500, 170, 110), ellipse(330, 600, 110, 170), ellipse(160, 500, 170, 110), ellipse(330, 500, 90, 90),
                )),
                region("leaves", compound(
                    "M 320 650 C 170 720 110 890 190 1040 C 340 980 410 820 320 650 Z",
                    "M 390 700 C 560 730 660 880 620 1040 C 440 1000 350 870 390 700 Z",
                )),
            ],
            [
                "M 820 760 C 850 570 1050 480 1200 620 C 1330 750 1220 980 1010 960 C 850 940 770 800 820 680",
                "M 1600 970 C 1660 1020 1730 1020 1780 970",
            ],
        ),
        drawing(
            "happy_sun",
            "Happy Sun",
            [
                region("rays", compound(
                    polygon((1024, 40), (1120, 300), (928, 300)),
                    polygon((1024, 1496), (1120, 1236), (928, 1236)),
                    polygon((250, 768), (510, 672), (510, 864)),
                    polygon((1798, 768), (1538, 672), (1538, 864)),
                    polygon((470, 220), (700, 390), (570, 520)),
                    polygon((1578, 220), (1478, 520), (1348, 390)),
                    polygon((470, 1316), (570, 1016), (700, 1146)),
                    polygon((1578, 1316), (1348, 1146), (1478, 1016)),
                )),
                region("sun", ellipse(1024, 768, 500, 500)),
                region("eyes", compound(ellipse(850, 690, 48, 62), ellipse(1198, 690, 48, 62)), INK),
                region("cheeks", compound(ellipse(760, 865, 85, 55), ellipse(1288, 865, 85, 55))),
                region("clouds", compound(
                    "M 60 1210 C 60 1070 210 1010 300 1110 C 390 960 620 1040 600 1210 C 520 1340 170 1340 60 1210 Z",
                    "M 1450 1240 C 1430 1080 1600 1010 1700 1120 C 1810 980 2010 1080 1980 1250 C 1880 1360 1530 1360 1450 1240 Z",
                ), PAPER_WHITE),
                region("little_rainbow", compound(
                    "M 160 520 C 250 260 520 210 700 400 L 630 470 C 490 330 300 360 230 560 Z",
                    "M 240 550 C 310 350 500 330 630 470 L 550 550 C 470 470 360 470 310 590 Z",
                )),
            ],
            [
                "M 820 865 C 900 1010 1148 1010 1228 865",
                "M 920 780 C 970 820 1078 820 1128 780",
            ],
        ),
        drawing(
            "city_bus",
            "City Bus",
            [
                region("bus_body", rounded_rect(220, 360, 1600, 820, 150)),
                region("windows", compound(
                    rounded_rect(340, 470, 330, 300, 45),
                    rounded_rect(730, 470, 330, 300, 45),
                    rounded_rect(1120, 470, 330, 300, 45),
                    rounded_rect(1510, 470, 190, 300, 45),
                ), PAPER_WHITE),
                region("door", rounded_rect(1430, 810, 270, 360, 35), PAPER_WHITE),
                region("stripe", rounded_rect(260, 820, 1120, 120, 30)),
                region("wheels", compound(ellipse(570, 1170, 180, 180), ellipse(1480, 1170, 180, 180)), INK),
                region("hubcaps", compound(ellipse(570, 1170, 80, 80), ellipse(1480, 1170, 80, 80)), PAPER_WHITE),
                region("headlights", compound(ellipse(300, 980, 65, 50), ellipse(1740, 980, 65, 50))),
                region("route_sign", rounded_rect(730, 250, 580, 170, 55), PAPER_WHITE),
                region("road", rounded_rect(80, 1370, 1888, 90, 40)),
            ],
            [
                "M 1510 850 V 1130 M 1600 850 V 1130",
                "M 870 300 H 1170",
                "M 820 1415 H 1030 M 1120 1415 H 1330",
            ],
        ),
        drawing(
            "rescue_helicopter",
            "Rescue Helicopter",
            [
                region("tail_boom", "M 520 690 L 160 540 L 120 720 L 650 900 Z"),
                region("tail_fin", polygon((180, 590), (80, 250), (340, 470), (360, 690))),
                region("body", "M 520 650 C 650 390 1040 300 1380 440 C 1620 540 1750 760 1640 970 C 1510 1190 860 1220 560 1030 C 420 940 420 780 520 650 Z"),
                region("cockpit", "M 1160 450 C 1400 430 1580 580 1640 760 C 1470 820 1270 800 1110 700 Z", PAPER_WHITE),
                region("cabin_window", rounded_rect(700, 560, 360, 300, 70), PAPER_WHITE),
                region("rescue_badge", compound(rounded_rect(820, 900, 300, 170, 55), polygon((945, 925), (995, 925), (995, 970), (1040, 970), (1040, 1020), (995, 1020), (995, 1060), (945, 1060), (945, 1020), (900, 1020), (900, 970), (945, 970)))),
                region("main_rotor", compound(rounded_rect(330, 250, 1380, 70, 35), rounded_rect(980, 200, 90, 300, 35))),
                region("tail_rotor", compound(rounded_rect(90, 500, 320, 55, 25), rounded_rect(220, 370, 55, 320, 25))),
                region("skids", compound(
                    "M 600 1170 C 700 1320 1250 1340 1430 1210 L 1470 1260 C 1260 1450 650 1420 540 1210 Z",
                    rounded_rect(620, 1120, 70, 220, 25), rounded_rect(1360, 1100, 70, 230, 25),
                )),
                region("cloud", "M 1480 1260 C 1460 1130 1600 1060 1700 1140 C 1780 1020 1970 1110 1940 1260 C 1850 1380 1570 1380 1480 1260 Z", PAPER_WHITE),
            ],
            [
                "M 500 850 H 330",
                "M 850 710 H 950",
                "M 1210 520 C 1360 530 1480 610 1550 720",
            ],
        ),
        drawing(
            "family_picnic",
            "Family Picnic",
            [
                region("blanket", polygon((300, 1100), (1580, 1020), (1870, 1420), (200, 1450))),
                region("blanket_checks", compound(
                    polygon((600, 1080), (820, 1065), (900, 1435), (650, 1440)),
                    polygon((1120, 1050), (1340, 1035), (1500, 1425), (1250, 1430)),
                    polygon((250, 1240), (1780, 1160), (1830, 1260), (220, 1350)),
                )),
                region("adult_body", "M 440 700 C 530 560 760 540 870 700 L 980 1100 L 350 1130 Z"),
                region("adult_head", ellipse(650, 470, 210, 220)),
                region("adult_hair", "M 450 480 C 390 220 610 120 800 230 C 920 310 880 490 820 560 C 780 400 650 320 450 480 Z"),
                region("child_body", "M 1110 780 C 1200 640 1420 650 1510 800 L 1610 1110 L 1030 1130 Z"),
                region("child_head", ellipse(1320, 570, 190, 200)),
                region("child_hair", "M 1140 570 C 1080 350 1280 250 1450 350 C 1530 410 1530 540 1490 610 C 1400 470 1260 430 1140 570 Z"),
                region("eyes", compound(ellipse(590, 480, 25, 34), ellipse(710, 480, 25, 34), ellipse(1260, 575, 24, 32), ellipse(1370, 575, 24, 32)), INK),
                region("basket", rounded_rect(820, 930, 390, 300, 60)),
                region("basket_handle", "M 870 980 C 880 720 1160 700 1170 980 L 1090 980 C 1080 820 960 820 950 980 Z"),
                region("fruit", compound(ellipse(850, 880, 75, 75), ellipse(980, 850, 80, 80), ellipse(1110, 890, 75, 75))),
                region("sun", ellipse(1770, 260, 170, 170)),
            ],
            [
                "M 560 570 C 610 630 690 630 740 570",
                "M 1250 660 C 1290 710 1360 710 1400 660",
                "M 500 790 C 630 860 760 850 860 780",
                "M 1120 850 C 1240 910 1390 900 1500 840",
            ],
        ),
        drawing(
            "bedtime_story",
            "Bedtime Story",
            [
                region("bed", rounded_rect(180, 920, 1688, 470, 100)),
                region("headboard", rounded_rect(120, 500, 170, 930, 70)),
                region("blanket", "M 300 990 C 650 860 1240 850 1760 990 L 1760 1370 L 300 1370 Z"),
                region("blanket_stars", compound(
                    polygon((520, 1110), (550, 1180), (625, 1185), (568, 1230), (590, 1300), (520, 1260), (450, 1300), (472, 1230), (415, 1185), (490, 1180)),
                    polygon((1450, 1080), (1480, 1150), (1555, 1155), (1498, 1200), (1520, 1270), (1450, 1230), (1380, 1270), (1402, 1200), (1345, 1155), (1420, 1150)),
                )),
                region("adult_body", "M 500 600 C 620 480 850 500 940 680 L 1000 1040 L 430 1040 Z"),
                region("adult_head", ellipse(700, 430, 200, 210)),
                region("child_body", "M 1120 700 C 1220 590 1430 610 1510 760 L 1580 1050 L 1040 1050 Z"),
                region("child_head", ellipse(1320, 540, 180, 190)),
                region("book", compound(
                    polygon((760, 690), (1020, 740), (1020, 1050), (740, 970)),
                    polygon((1020, 740), (1280, 680), (1300, 970), (1020, 1050)),
                ), PAPER_WHITE),
                region("pillow", rounded_rect(1320, 750, 430, 250, 90), PAPER_WHITE),
                region("eyes", compound(ellipse(650, 440, 24, 32), ellipse(750, 440, 24, 32), ellipse(1275, 550, 22, 30), ellipse(1365, 550, 22, 30)), INK),
                region("window", rounded_rect(1510, 120, 380, 470, 45), PAPER_WHITE),
                region("moon", "M 1740 190 C 1610 260 1610 430 1730 500 C 1560 520 1480 370 1530 240 C 1570 130 1670 100 1740 190 Z"),
            ],
            [
                "M 635 520 C 675 565 730 565 770 520",
                "M 1270 625 C 1305 665 1350 665 1385 625",
                "M 820 810 L 960 835 M 1080 825 L 1220 790",
                "M 1700 120 V 590 M 1510 350 H 1890",
            ],
        ),
        drawing(
            "friendly_robot",
            "Friendly Robot",
            [
                region("antenna", compound(rounded_rect(985, 100, 78, 230, 35), ellipse(1024, 100, 85, 85))),
                region("head", rounded_rect(590, 280, 868, 480, 120)),
                region("face_panel", rounded_rect(690, 390, 668, 260, 75), PAPER_WHITE),
                region("eyes", compound(ellipse(850, 505, 55, 65), ellipse(1198, 505, 55, 65)), INK),
                region("ears", compound(rounded_rect(480, 410, 150, 220, 55), rounded_rect(1418, 410, 150, 220, 55))),
                region("body", rounded_rect(650, 780, 748, 450, 100)),
                region("heart_screen", "M 1024 1130 C 900 1040 800 970 850 880 C 900 810 990 850 1024 920 C 1058 850 1148 810 1198 880 C 1248 970 1148 1040 1024 1130 Z"),
                region("arms", compound(rounded_rect(350, 820, 340, 125, 55), rounded_rect(1358, 820, 340, 125, 55))),
                region("hands", compound(ellipse(330, 880, 100, 100), ellipse(1718, 880, 100, 100))),
                region("legs", compound(rounded_rect(760, 1190, 170, 260, 55), rounded_rect(1118, 1190, 170, 260, 55))),
                region("feet", compound(rounded_rect(650, 1380, 350, 110, 50), rounded_rect(1048, 1380, 350, 110, 50))),
                region("buttons", compound(ellipse(850, 820, 35, 35), ellipse(1024, 820, 35, 35), ellipse(1198, 820, 35, 35))),
            ],
            [
                "M 860 585 C 940 660 1108 660 1188 585",
                "M 1024 390 V 650",
                "M 760 1060 H 860 M 1188 1060 H 1288",
            ],
        ),
        drawing(
            "dancing_robot",
            "Dancing Robot",
            [
                region("head", rounded_rect(650, 230, 748, 400, 100)),
                region("eyes", compound(ellipse(830, 420, 60, 75), ellipse(1218, 420, 60, 75)), PAPER_WHITE),
                region("pupils", compound(ellipse(845, 435, 24, 34), ellipse(1233, 435, 24, 34)), INK),
                region("antennae", compound(
                    rounded_rect(780, 80, 60, 200, 25), rounded_rect(1208, 80, 60, 200, 25), ellipse(810, 75, 65, 65), ellipse(1238, 75, 65, 65),
                )),
                region("body", "M 700 690 L 1348 690 L 1430 1110 L 620 1110 Z"),
                region("speaker", ellipse(1024, 900, 180, 180), PAPER_WHITE),
                region("speaker_center", ellipse(1024, 900, 75, 75)),
                region("arms", compound(
                    "M 680 740 L 500 650 L 350 400 L 250 470 L 400 820 L 650 930 Z",
                    "M 1368 740 L 1548 650 L 1698 400 L 1798 470 L 1648 820 L 1398 930 Z",
                )),
                region("hands", compound(ellipse(280, 420, 100, 100), ellipse(1768, 420, 100, 100))),
                region("legs", compound(
                    "M 760 1080 L 980 1080 L 850 1390 L 610 1320 Z",
                    "M 1080 1080 L 1300 1080 L 1450 1320 L 1210 1410 Z",
                )),
                region("feet", compound(rounded_rect(500, 1280, 390, 130, 55), rounded_rect(1190, 1300, 390, 130, 55))),
                region("music_notes", compound(
                    "M 170 900 H 240 V 1120 C 170 1070 90 1120 110 1190 C 140 1270 280 1240 280 1140 V 850 H 170 Z",
                    "M 1740 930 H 1810 V 1160 C 1740 1110 1660 1160 1680 1230 C 1710 1310 1850 1280 1850 1180 V 880 H 1740 Z",
                )),
            ],
            [
                "M 850 530 C 940 590 1108 590 1198 530",
                "M 920 900 H 1128 M 1024 795 V 1005",
                "M 710 760 H 1338",
            ],
        ),
        drawing(
            "helper_robot",
            "Helper Robot",
            [
                region("head", rounded_rect(710, 210, 628, 360, 100)),
                region("visor", rounded_rect(800, 310, 448, 150, 65), PAPER_WHITE),
                region("eyes", compound(ellipse(910, 385, 38, 48), ellipse(1138, 385, 38, 48)), INK),
                region("body", rounded_rect(650, 620, 748, 530, 110)),
                region("apron", "M 780 690 H 1268 L 1320 1080 H 728 Z", PAPER_WHITE),
                region("pocket", rounded_rect(870, 900, 308, 150, 45)),
                region("arms", compound(rounded_rect(350, 700, 340, 120, 50), rounded_rect(1358, 700, 340, 120, 50))),
                region("hands", compound(ellipse(330, 760, 95, 95), ellipse(1718, 760, 95, 95))),
                region("tray", rounded_rect(280, 810, 1488, 100, 40)),
                region("blocks", compound(rounded_rect(500, 660, 180, 160, 25), rounded_rect(1370, 640, 180, 180, 25))),
                region("cup", "M 970 680 H 1160 L 1120 820 H 1010 Z M 1150 710 C 1260 680 1270 810 1150 800 Z"),
                region("wheel_base", rounded_rect(700, 1140, 648, 220, 90)),
                region("wheels", compound(ellipse(780, 1360, 130, 130), ellipse(1268, 1360, 130, 130)), INK),
                region("hubcaps", compound(ellipse(780, 1360, 55, 55), ellipse(1268, 1360, 55, 55)), PAPER_WHITE),
            ],
            [
                "M 900 500 C 950 545 1098 545 1148 500",
                "M 960 955 H 1088",
                "M 560 700 V 800 M 1460 680 V 800",
            ],
        ),
        drawing(
            "rover_robot",
            "Rover Robot",
            [
                region("ground", "M 80 1320 C 370 1210 650 1280 900 1250 C 1200 1210 1510 1140 1968 1290 L 1968 1500 H 80 Z"),
                region("body", rounded_rect(600, 650, 848, 420, 95)),
                region("dome", "M 760 650 C 800 360 940 240 1024 240 C 1108 240 1248 360 1288 650 Z", PAPER_WHITE),
                region("camera_eye", rounded_rect(865, 390, 318, 150, 65)),
                region("lens", ellipse(1024, 465, 62, 62), PAPER_WHITE),
                region("antenna", compound(rounded_rect(995, 100, 58, 190, 25), ellipse(1024, 100, 65, 65))),
                region("solar_panels", compound(
                    polygon((600, 690), (220, 560), (120, 840), (600, 920)),
                    polygon((1448, 690), (1828, 560), (1928, 840), (1448, 920)),
                )),
                region("panel_cells", compound(
                    polygon((510, 700), (360, 650), (310, 830), (510, 870)),
                    polygon((320, 640), (235, 610), (175, 810), (265, 825)),
                    polygon((1538, 700), (1688, 650), (1738, 830), (1538, 870)),
                    polygon((1728, 640), (1813, 610), (1873, 810), (1783, 825)),
                ), PAPER_WHITE),
                region("wheels", compound(ellipse(650, 1120, 180, 180), ellipse(950, 1180, 180, 180), ellipse(1098, 1180, 180, 180), ellipse(1398, 1120, 180, 180)), INK),
                region("hubcaps", compound(ellipse(650, 1120, 75, 75), ellipse(950, 1180, 75, 75), ellipse(1098, 1180, 75, 75), ellipse(1398, 1120, 75, 75)), PAPER_WHITE),
                region("control_lights", compound(ellipse(820, 800, 40, 40), ellipse(1024, 800, 40, 40), ellipse(1228, 800, 40, 40))),
                region("rocks", compound(ellipse(280, 1280, 130, 70), ellipse(1730, 1200, 170, 90))),
            ],
            [
                "M 680 920 H 1368",
                "M 820 700 V 900 M 1024 700 V 900 M 1228 700 V 900",
                "M 160 1380 C 500 1330 720 1380 940 1350",
            ],
        ),
    ]


def write_preview(definition: dict[str, Any], output: Path) -> None:
    width = definition["viewBox"]["width"]
    height = definition["viewBox"]["height"]
    elements = [
        f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {width} {height}">',
        f'<rect width="{width}" height="{height}" fill="#FFFFFF"/>',
    ]
    for index, item in enumerate(definition["regions"]):
        elements.append(
            f'<path d={quoteattr(item["path"])} '
            f'fill="{PREVIEW_COLORS[index % len(PREVIEW_COLORS)]}" '
            'stroke="#2D2A32" stroke-width="14" stroke-linecap="round" '
            'stroke-linejoin="round"/>'
        )
    for path in definition["outlines"]:
        elements.append(
            f'<path d={quoteattr(path)} fill="none" stroke="#2D2A32" '
            'stroke-width="11" stroke-linecap="round" stroke-linejoin="round"/>'
        )
    elements.append("</svg>")
    output.write_text("\n".join(elements) + "\n", encoding="utf-8")


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument(
        "output_directory",
        nargs="?",
        type=Path,
        default=Path("app/src/main/assets/drawings"),
    )
    parser.add_argument("--preview-directory", type=Path)
    args = parser.parse_args()
    args.output_directory.mkdir(parents=True, exist_ok=True)

    generated = definitions()
    for definition in generated:
        output = args.output_directory / f"{definition['id']}.json"
        output.write_text(json.dumps(definition, indent=2) + "\n", encoding="utf-8")
        if args.preview_directory is not None:
            args.preview_directory.mkdir(parents=True, exist_ok=True)
            write_preview(
                definition,
                args.preview_directory / f"{definition['id']}.svg",
            )
    print(f"Generated {len(generated)} drawings in {args.output_directory}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
