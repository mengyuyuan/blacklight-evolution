"""Exercise the public item generator against isolated real-resource fixtures."""
from contextlib import redirect_stdout
import io
import json
from pathlib import Path
import tempfile
import unittest

from PIL import Image

import build_vehicle_items as builder


class VehicleItemTest(unittest.TestCase):
    def setUp(self):
        self.directory = tempfile.TemporaryDirectory(prefix="m6-items-")
        self.addCleanup(self.directory.cleanup)
        self.root = Path(self.directory.name)
        self.assets = self.root / "src/main/resources/assets/blacklight"
        (self.assets / "military").mkdir(parents=True)
        (self.assets / "lang").mkdir()
        origin = builder.ROOT / "src/main/resources/assets/blacklight"
        (self.assets / "military/vehicle-models.json").write_bytes((origin / "military/vehicle-models.json").read_bytes())
        for language in ("zh_cn", "en_us"):
            (self.assets / "lang" / (language + ".json")).write_text(
                '{"unrelated.fixture":"retain","hud.blacklight.vehicle":"client-owned format"}', encoding="utf8")

    def test_generated_models_are_valid_volumes_with_resolved_faces_and_all_contexts(self):
        builder.generate(self.root, False, False)
        names = [f"{faction}_{kind}_chassis" for faction in ("military", "blackwatch")
                 for kind in ("truck", "apc", "tank")]
        names += ["military_fuel_can", "tank_he_shell", "tank_ap_shell", "autocannon_round", "vehicle_repair_parts"]
        signatures = set()
        for name in names:
            model = json.loads((self.assets / "models/item" / (name + ".json")).read_text(encoding="utf8"))
            self.assertEqual("minecraft:block/block", model["parent"])
            self.assertEqual({"gui", "ground", "fixed", "head", "firstperson_righthand",
                              "firstperson_lefthand", "thirdperson_righthand", "thirdperson_lefthand"}, set(model["display"]))
            self.assertTrue(model["elements"], name)
            signatures.add(json.dumps(model, sort_keys=True))
            for element in model["elements"]:
                for low, high in zip(element["from"], element["to"]):
                    self.assertLess(low, high, (name, element["name"]))
                    self.assertTrue(-16 <= low <= high <= 32)
                self.assertEqual({"north", "south", "east", "west", "up", "down"}, set(element["faces"]))
                for face in element["faces"].values():
                    self.assertIn(face["texture"][1:], model["textures"])
                    self.assertTrue(all(0 <= value <= 16 for value in face["uv"]), (name, face))
                if "rotation" in element:
                    self.assertIn(element["rotation"]["angle"], [-45, -22.5, 0, 22.5, 45])
            with Image.open(self.assets / "textures/item" / (name+".png")) as texture:
                self.assertEqual((32,32) if name.endswith("_chassis") else (128,128), texture.size)
        self.assertEqual(len(names), len(signatures))
        builder.generate(self.root, False, True)

    def test_miniatures_preserve_production_parts_proportions_and_faction_skin(self):
        builder.generate(self.root, False, False)
        atlas=json.loads((self.root/'src/main/resources/assets/minecraft/atlases/blocks.json').read_text('utf8'))
        source = json.loads((self.assets / "military/vehicle-models.json").read_text("utf8"))
        for faction in ("military", "blackwatch"):
            self.assertIn({'type':'minecraft:single','resource':f'blacklight:entity/military_vehicles_{faction}'},atlas['sources'])
            for kind in ("truck", "apc", "tank"):
                model = json.loads((self.assets / f"models/item/{faction}_{kind}_chassis.json").read_text("utf8"))
                self.assertEqual(f"blacklight:entity/military_vehicles_{faction}", model["textures"]["skin"])
                # The inventory uses stepped wheel profiles. The remaining geometry,
                # including mirrors, hatches and hinges, shares the world model.
                parts = [p for p in source["chassis"][kind]["parts"] if "_wheel_" not in p["name"]]
                names = {p["name"] for p in parts}
                body = [e for e in model["elements"] if e["name"] in names]
                self.assertEqual([p["name"] for p in parts], [e["name"] for e in body])
                # Quarter turns rotate the dimensions but must not stretch
                # a single axis, including linked cleats on the return run.
                ratios = [a/b for p,e in zip(parts,body)
                          for a,b in zip(sorted(y-x for x,y in zip(e["from"],e["to"])),sorted(p["box"][3:]))]
                for e in body:
                    if 'rotation' in e:
                        self.assertIn(e['rotation']['angle'], (-45,-22.5,22.5,45))
                        self.assertIn(e['rotation']['axis'], 'xyz')
                if kind!='truck':
                    self.assertTrue(any('_tread_' in e['name'] and 'rotation' in e for e in body))
                self.assertLess(max(ratios)-min(ratios), .00002, "body and fittings share one scale")
                wheels = [e["name"] for e in model["elements"] if e["name"] not in names]
                self.assertEqual(len(wheels),len(set(wheels)))
                for side in ("left","right"):
                    if kind=="truck":
                        for axle in range(1,4):
                            prefix=f"{side}_wheel_{axle}_tire_"
                            self.assertEqual(7 if axle==1 else 14,sum(n.startswith(prefix) for n in wheels))
                    else:
                        for i in range(1,7 if kind=="apc" else 8):
                            self.assertEqual(7,sum(n.startswith(f"track_{side}_road_{i}_tire_") for n in wheels))
                        if kind=="tank":
                            self.assertEqual(13,sum(n.startswith(f"track_{side}_sprocket_tooth_") for n in wheels))


    def test_actual_names_tooltips_and_both_recipe_formats_keep_persisted_ids(self):
        for forge in (False, True):
            builder.generate(self.root, forge, False)
            for language in ("zh_cn", "en_us"):
                entries = json.loads((self.assets / "lang" / (language + ".json")).read_text(encoding="utf8"))
                self.assertEqual("retain", entries["unrelated.fixture"])
                self.assertEqual("client-owned format", entries["hud.blacklight.vehicle"])
                for faction in ("military", "blackwatch"):
                    for kind in ("truck", "apc", "tank"):
                        name = faction+"_"+kind+"_chassis"
                        label = entries["item.blacklight."+name]
                        self.assertNotIn("Empty Chassis", label)
                        self.assertNotIn("空底盘", label)
                        recipe = self.root / "src/main/resources/data/blacklight" / ("recipes" if forge else "recipe") / (name+".json")
                        result = json.loads(recipe.read_text(encoding="utf8"))["result"]
                        self.assertEqual("blacklight:"+name, result["item" if forge else "id"])
                self.assertIn("tooltip.blacklight.vehicle.place", entries)
                self.assertIn("tooltip.blacklight.vehicle.supply", entries)
            builder.generate(self.root, forge, True)

    def test_latest_supply_contract_has_no_active_refueling_instruction(self):
        builder.generate(self.root, False, False)
        for language in ("zh_cn", "en_us"):
            entries = json.loads((self.assets / "lang" / (language+".json")).read_text(encoding="utf8"))
            self.assertEqual(
                "放置完整车辆，初始无弹药，驾驶无需燃油" if language == "zh_cn" else
                "Places a complete vehicle, initially without ammunition; driving requires no fuel",
                entries["tooltip.blacklight.vehicle.place"])
            self.assertEqual(
                "停稳下车，持对应弹药/维修件右键车辆" if language == "zh_cn" else
                "Stop and dismount, then right-click the vehicle with matching ammunition or repair parts",
                entries["tooltip.blacklight.vehicle.supply"])
            fuel = entries["tooltip.blacklight.military_fuel_can"]
            self.assertIn("未启用" if language == "zh_cn" else "inactive", fuel)
            self.assertNotIn("加油" if language == "zh_cn" else "refuel", fuel)
            self.assertEqual(3, entries["hud.blacklight.vehicle_status"].count("%s"))
            self.assertNotIn("燃" if language == "zh_cn" else "fuel", entries["hud.blacklight.vehicle_status"].lower())
            for key in ("hud.blacklight.vehicle_primary", "hud.blacklight.vehicle_secondary"):
                self.assertEqual(1, entries[key].count("%s"))
            hint = entries["hud.blacklight.vehicle_supply_hint"]
            self.assertIn("弹药" if language == "zh_cn" else "ammunition", hint)
            self.assertNotIn("燃" if language == "zh_cn" else "fuel", hint.lower())

    def test_public_receipt_separates_active_items_from_preserved_fuel_in_both_formats(self):
        expected_active = {f"{faction}_{kind}_chassis" for faction in ("military", "blackwatch")
                           for kind in ("truck", "apc", "tank")}
        expected_active.update(("autocannon_round", "tank_he_shell", "tank_ap_shell", "vehicle_repair_parts"))
        expected_active.update(("rifle_round", "machine_gun_round", "grenade_round", "rocket_round", "missile_round"))
        for forge in (False, True):
            for check in (False, True):
                stream = io.StringIO()
                with redirect_stdout(stream):
                    builder.generate(self.root, forge, check)
                receipt = json.loads(stream.getvalue())
                self.assertEqual(expected_active, set(receipt["active"]["items"]))
                self.assertEqual(["military_fuel_can"], receipt["preserved"]["items"])
                self.assertEqual(15, receipt["active"]["recipes"])
                self.assertEqual(10, receipt["active"]["models"])
                self.assertEqual(10, receipt["active"]["textures"])
                self.assertEqual(11, receipt["models"])
                self.assertEqual(1, receipt["preserved"]["recipes"])
                self.assertEqual("exclude_from_game_build", receipt["preserved"]["recipePolicy"])
                self.assertEqual(39, receipt["outputFiles"])
            folder = self.root / "src/main/resources/data/blacklight" / ("recipes" if forge else "recipe")
            for name in expected_active | {"military_fuel_can"}:
                recipe = json.loads((folder / (name+".json")).read_text(encoding="utf8"))
                self.assertEqual("blacklight:"+name, recipe["result"]["item" if forge else "id"])
                if name in expected_active:
                    self.assertNotIn("military_fuel_can", json.dumps(recipe))

    def test_check_rejects_stale_active_and_preserved_resources_without_writing(self):
        builder.generate(self.root, False, False)
        recipe_folder = self.root / "src/main/resources/data/blacklight/recipe"
        paths = [self.assets / "textures/item/tank_he_shell.png", recipe_folder / "tank_ap_shell.json",
                 recipe_folder / "machine_gun_round.json",
                 recipe_folder / "military_fuel_can.json", self.assets / "models/item/military_fuel_can.json",
                 self.assets / "lang/zh_cn.json"]
        for path in paths:
            with self.subTest(resource=path.name):
                original = path.read_bytes()
                if path.name == "zh_cn.json":
                    entries = json.loads(original)
                    entries["tooltip.blacklight.vehicle.place"] = "stale"
                    path.write_text(json.dumps(entries), encoding="utf8")
                else:
                    path.write_bytes(original+b"stale")
                snapshot = {p: (p.read_bytes(), p.stat().st_mtime_ns)
                            for p in (self.root / "src/main/resources").rglob("*") if p.is_file()}
                with self.assertRaisesRegex(AssertionError, "Stale generated|Missing vehicle translations"):
                    builder.generate(self.root, False, True)
                self.assertEqual(snapshot, {p: (p.read_bytes(), p.stat().st_mtime_ns) for p in snapshot})
                path.write_bytes(original)
        builder.generate(self.root, False, True)

    def test_public_generator_gives_each_of_ten_ammunition_inputs_one_expected_result(self):
        cases = {
            "rifle_round": (["iron_ingot", "gunpowder"], 16),
            "machine_gun_round": (["iron_ingot", "copper_ingot", "gunpowder"], 16),
            "grenade_round": (["iron_ingot", "iron_ingot", "gunpowder"], 2),
            "rocket_round": (["iron_ingot", "iron_ingot", "gunpowder", "paper"], 2),
            "missile_round": (["iron_ingot", "iron_ingot", "gunpowder", "paper", "redstone"], 2),
            "thermobaric_round": (["iron_ingot", "gunpowder", "blaze_powder"], 2),
            "infection_round": (["iron_ingot", "gunpowder", "blacklight:blacklight_sample"], 2),
            "autocannon_round": (["iron_ingot", "iron_ingot", "copper_ingot", "gunpowder"], 8),
            "tank_he_shell": (["iron_ingot", "iron_ingot", "gunpowder", "gunpowder", "copper_ingot"], 1),
            "tank_ap_shell": (["iron_ingot", "iron_ingot", "iron_ingot", "gunpowder", "copper_ingot"], 1),
        }
        origin = builder.ROOT / "src/main/resources/data/blacklight"
        forge = (origin / "recipes/rifle_round.json").is_file()
        folder = "recipes" if forge else "recipe"
        target = self.root / "src/main/resources/data/blacklight" / folder
        target.mkdir(parents=True)
        for name in cases:
            (target / (name+".json")).write_bytes((origin / folder / (name+".json")).read_bytes())
        builder.generate(self.root, forge, False)
        recipes = {name: json.loads((target / (name+".json")).read_text(encoding="utf8")) for name in cases}
        signatures = {}
        for name, recipe in recipes.items():
            self.assertEqual("minecraft:crafting_shapeless", recipe["type"])
            signatures[name] = tuple(sorted(ingredient["item"] for ingredient in recipe["ingredients"]))
        for name, (items, count) in cases.items():
            with self.subTest(ammunition=name):
                wanted = tuple(sorted(item if ":" in item else "minecraft:"+item for item in items))
                matches = sorted(other for other, signature in signatures.items() if signature == wanted)
                self.assertEqual([name], matches, "each ordinary crafting input must identify only its intended ammunition")
                self.assertEqual({"item" if forge else "id": "blacklight:"+name, "count": count}, recipes[name]["result"])
        self.assertEqual(10, len(set(signatures.values())), "all ten ammunition multisets must differ")

    def test_recipe_only_mode_keeps_language_and_model_inputs_untouched_in_both_formats(self):
        snapshot = {p: (p.read_bytes(), p.stat().st_mtime_ns) for p in self.assets.rglob("*") if p.is_file()}
        for forge in (False, True):
            for check in (False, True):
                stream = io.StringIO()
                with redirect_stdout(stream):
                    builder.generate(self.root, forge, check, recipes_only=True)
                receipt = json.loads(stream.getvalue())
                self.assertEqual(16, receipt["outputFiles"])
                self.assertEqual(16, receipt["recipes"])
                self.assertEqual(0, receipt["models"])
                self.assertEqual(0, receipt["active"]["textures"])
                self.assertEqual(0, receipt["preserved"]["models"])
                self.assertEqual(snapshot, {p: (p.read_bytes(), p.stat().st_mtime_ns)
                                            for p in self.assets.rglob("*") if p.is_file()})


if __name__ == "__main__":
    unittest.main()
