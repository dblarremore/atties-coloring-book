#!/usr/bin/env python3
"""Validate packaged coloring-book catalog and drawing definition files."""

from __future__ import annotations

import argparse
import json
import re
import struct
import sys
from pathlib import Path
from typing import Any

COLOR_PATTERN = re.compile(r"^#[0-9A-Fa-f]{6}([0-9A-Fa-f]{2})?$")
PATH_COMMAND_PATTERN = re.compile(r"[A-Za-z]")
SUPPORTED_PATH_COMMANDS = frozenset("MmLlHhVvCcSsQqTtAaZz")
RESERVED_REGION_IDS = frozenset({"page_background"})


class ValidationErrors:
    def __init__(self) -> None:
        self.messages: list[str] = []

    def require(self, condition: bool, message: str) -> None:
        if not condition:
            self.messages.append(message)


def load_json(path: Path, errors: ValidationErrors) -> dict[str, Any] | None:
    try:
        with path.open(encoding="utf-8") as source:
            value = json.load(source)
    except (OSError, json.JSONDecodeError) as exception:
        errors.messages.append(f"{path}: cannot read valid JSON: {exception}")
        return None

    if not isinstance(value, dict):
        errors.messages.append(f"{path}: root value must be an object")
        return None
    return value


def validate_path_data(
    path_data: Any,
    *,
    location: str,
    must_be_closed: bool,
    errors: ValidationErrors,
) -> None:
    if not isinstance(path_data, str) or not path_data.strip():
        errors.messages.append(f"{location}: path must be a non-empty string")
        return

    commands = PATH_COMMAND_PATTERN.findall(path_data)
    errors.require(bool(commands), f"{location}: path has no drawing commands")
    unsupported = sorted(set(commands) - SUPPORTED_PATH_COMMANDS)
    errors.require(
        not unsupported,
        f"{location}: unsupported path commands: {', '.join(unsupported)}",
    )
    errors.require(
        commands[0] in {"M", "m"},
        f"{location}: path must begin with a move command",
    )
    if must_be_closed:
        errors.require(
            commands[-1] in {"Z", "z"},
            f"{location}: fill region path must be closed",
        )


def validate_drawing(
    drawing_path: Path,
    expected_id: str,
    assets_root: Path,
    errors: ValidationErrors,
) -> None:
    drawing = load_json(drawing_path, errors)
    if drawing is None:
        return

    location = str(drawing_path)
    errors.require(
        drawing.get("schemaVersion") == 1,
        f"{location}: schemaVersion must be 1",
    )
    content_version = drawing.get("contentVersion")
    errors.require(
        isinstance(content_version, int) and content_version > 0,
        f"{location}: contentVersion must be a positive integer",
    )
    errors.require(
        drawing.get("id") == expected_id,
        f"{location}: id must match catalog id {expected_id!r}",
    )
    errors.require(
        isinstance(drawing.get("title"), str) and bool(drawing.get("title", "").strip()),
        f"{location}: title must be a non-empty string",
    )

    view_box = drawing.get("viewBox")
    errors.require(isinstance(view_box, dict), f"{location}: viewBox must be an object")
    if isinstance(view_box, dict):
        for dimension in ("width", "height"):
            value = view_box.get(dimension)
            errors.require(
                isinstance(value, (int, float)) and value > 0,
                f"{location}: viewBox.{dimension} must be positive",
            )

    line_art = drawing.get("lineArt")
    if line_art is not None:
        errors.require(
            isinstance(line_art, dict),
            f"{location}: lineArt must be an object",
        )
        if isinstance(line_art, dict):
            line_art_asset = line_art.get("asset")
            errors.require(
                isinstance(line_art_asset, str) and bool(line_art_asset.strip()),
                f"{location}: lineArt.asset must be a non-empty string",
            )
            for dimension in ("width", "height"):
                value = line_art.get(dimension)
                errors.require(
                    isinstance(value, int) and value > 0,
                    f"{location}: lineArt.{dimension} must be a positive integer",
                )
                if isinstance(view_box, dict):
                    errors.require(
                        value == view_box.get(dimension),
                        f"{location}: lineArt.{dimension} must match viewBox",
                    )
            errors.require(
                line_art.get("blendMode") == "multiply",
                f"{location}: lineArt.blendMode must be 'multiply'",
            )
            if isinstance(line_art_asset, str) and line_art_asset:
                line_art_path = (assets_root / line_art_asset).resolve()
                errors.require(
                    assets_root in line_art_path.parents,
                    f"{location}: lineArt asset must remain inside assets",
                )
                if assets_root in line_art_path.parents:
                    errors.require(
                        line_art_path.is_file(),
                        f"{location}: lineArt asset does not exist: {line_art_asset}",
                    )
                    if line_art_path.is_file():
                        try:
                            with line_art_path.open("rb") as source:
                                header = source.read(24)
                            is_png = (
                                header[:8] == b"\x89PNG\r\n\x1a\n"
                                and header[12:16] == b"IHDR"
                            )
                            errors.require(
                                is_png,
                                f"{location}: lineArt asset must be a PNG",
                            )
                            if is_png:
                                png_width, png_height = struct.unpack(">II", header[16:24])
                                errors.require(
                                    png_width == line_art.get("width")
                                    and png_height == line_art.get("height"),
                                    f"{location}: lineArt PNG dimensions do not match metadata",
                                )
                        except OSError as exception:
                            errors.messages.append(
                                f"{location}: cannot inspect lineArt PNG: {exception}"
                            )

    regions = drawing.get("regions")
    errors.require(isinstance(regions, list), f"{location}: regions must be an array")
    if isinstance(regions, list):
        errors.require(
            len(regions) >= 3,
            f"{location}: a drawing must contain at least three fill regions",
        )
        region_ids: set[str] = set()
        for index, region in enumerate(regions):
            region_location = f"{location}: regions[{index}]"
            if not isinstance(region, dict):
                errors.messages.append(f"{region_location}: must be an object")
                continue

            region_id = region.get("id")
            errors.require(
                isinstance(region_id, str) and bool(region_id.strip()),
                f"{region_location}: id must be a non-empty string",
            )
            if isinstance(region_id, str):
                errors.require(
                    region_id not in region_ids,
                    f"{region_location}: duplicate region id {region_id!r}",
                )
                errors.require(
                    region_id not in RESERVED_REGION_IDS,
                    f"{region_location}: region id {region_id!r} is reserved",
                )
                region_ids.add(region_id)

            color = region.get("defaultColor")
            errors.require(
                isinstance(color, str) and bool(COLOR_PATTERN.fullmatch(color)),
                f"{region_location}: defaultColor must be #RRGGBB or #AARRGGBB",
            )
            validate_path_data(
                region.get("path"),
                location=f"{region_location}.path",
                must_be_closed=True,
                errors=errors,
            )

    outlines = drawing.get("outlines", [])
    errors.require(isinstance(outlines, list), f"{location}: outlines must be an array")
    if isinstance(outlines, list):
        for index, outline in enumerate(outlines):
            validate_path_data(
                outline,
                location=f"{location}: outlines[{index}]",
                must_be_closed=False,
                errors=errors,
            )


def validate_catalog(catalog_path: Path) -> list[str]:
    errors = ValidationErrors()
    catalog_path = catalog_path.resolve()
    catalog = load_json(catalog_path, errors)
    if catalog is None:
        return errors.messages

    errors.require(
        catalog.get("schemaVersion") == 1,
        f"{catalog_path}: schemaVersion must be 1",
    )
    entries = catalog.get("drawings")
    errors.require(
        isinstance(entries, list),
        f"{catalog_path}: drawings must be an array",
    )
    if not isinstance(entries, list):
        return errors.messages

    errors.require(
        len(entries) >= 24,
        f"{catalog_path}: milestone M5 requires at least 24 drawings",
    )
    assets_root = catalog_path.parent.parent.resolve()
    drawing_ids: set[str] = set()

    for index, entry in enumerate(entries):
        location = f"{catalog_path}: drawings[{index}]"
        if not isinstance(entry, dict):
            errors.messages.append(f"{location}: must be an object")
            continue

        drawing_id = entry.get("id")
        errors.require(
            isinstance(drawing_id, str) and bool(drawing_id.strip()),
            f"{location}: id must be a non-empty string",
        )
        if not isinstance(drawing_id, str) or not drawing_id:
            continue
        errors.require(
            drawing_id not in drawing_ids,
            f"{location}: duplicate drawing id {drawing_id!r}",
        )
        drawing_ids.add(drawing_id)

        for field in ("title", "category", "asset"):
            value = entry.get(field)
            errors.require(
                isinstance(value, str) and bool(value.strip()),
                f"{location}: {field} must be a non-empty string",
            )

        asset = entry.get("asset")
        if not isinstance(asset, str) or not asset:
            continue
        drawing_path = (assets_root / asset).resolve()
        errors.require(
            drawing_path == assets_root or assets_root in drawing_path.parents,
            f"{location}: asset path must remain inside the assets directory",
        )
        if drawing_path != assets_root and assets_root in drawing_path.parents:
            validate_drawing(drawing_path, drawing_id, assets_root, errors)

    return errors.messages


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("catalog", type=Path)
    args = parser.parse_args()

    messages = validate_catalog(args.catalog)
    if messages:
        print("Catalog validation failed:", file=sys.stderr)
        for message in messages:
            print(f"- {message}", file=sys.stderr)
        return 1

    print(f"Catalog validation passed: {args.catalog}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
