"""Host-side capacity tests for the packaged-content validator."""

from __future__ import annotations

import json
import struct
import tempfile
import unittest
from pathlib import Path

from generate_catalog_expansion import definitions
from validate_catalog import validate_catalog


class CatalogCapacityTest(unittest.TestCase):
    def test_expansion_generator_has_unique_bounded_drawings(self) -> None:
        generated = definitions()
        drawing_ids = [drawing["id"] for drawing in generated]

        self.assertEqual(18, len(generated))
        self.assertEqual(len(drawing_ids), len(set(drawing_ids)))
        self.assertEqual(
            {
                "friendly_robot",
                "dancing_robot",
                "helper_robot",
                "rover_robot",
            },
            set(drawing_ids) & {
                "friendly_robot",
                "dancing_robot",
                "helper_robot",
                "rover_robot",
            },
        )
        for drawing in generated:
            self.assertEqual(2, drawing["contentVersion"])
            self.assertGreaterEqual(len(drawing["regions"]), 6)
            self.assertLessEqual(len(drawing["regions"]), 20)

    def test_validates_250_entry_catalog(self) -> None:
        with tempfile.TemporaryDirectory() as temporary_directory:
            assets_root = Path(temporary_directory) / "assets"
            catalog_directory = assets_root / "catalog"
            drawings_directory = assets_root / "drawings"
            line_art_directory = assets_root / "line_art"
            catalog_directory.mkdir(parents=True)
            drawings_directory.mkdir()
            line_art_directory.mkdir()

            line_art_path = line_art_directory / "capacity.png"
            line_art_path.write_bytes(
                b"\x89PNG\r\n\x1a\n"
                + struct.pack(">I", 13)
                + b"IHDR"
                + struct.pack(">II", 2048, 1536)
            )

            entries = []
            for index in range(250):
                drawing_id = f"capacity_{index:03d}"
                asset_path = f"drawings/{drawing_id}.json"
                entries.append(
                    {
                        "id": drawing_id,
                        "title": f"Capacity Drawing {index + 1}",
                        "category": f"Category {index % 12 + 1}",
                        "asset": asset_path,
                    }
                )
                drawing = {
                    "schemaVersion": 1,
                    "contentVersion": 2,
                    "id": drawing_id,
                    "title": f"Capacity Drawing {index + 1}",
                    "viewBox": {"width": 2048, "height": 1536},
                    "regions": [
                        {
                            "id": f"region_{region_index}",
                            "path": "M 0 0 L 10 0 L 10 10 Z",
                            "defaultColor": "#FFFFFF",
                        }
                        for region_index in range(3)
                    ],
                    "outlines": [],
                }
                if index == 0:
                    drawing["lineArt"] = {
                        "asset": "line_art/capacity.png",
                        "width": 2048,
                        "height": 1536,
                        "blendMode": "multiply",
                    }
                (assets_root / asset_path).write_text(
                    json.dumps(drawing),
                    encoding="utf-8",
                )

            catalog_path = catalog_directory / "catalog.json"
            catalog_path.write_text(
                json.dumps({"schemaVersion": 1, "drawings": entries}),
                encoding="utf-8",
            )

            self.assertEqual([], validate_catalog(catalog_path))


if __name__ == "__main__":
    unittest.main()
