"""verify_lobby_region must treat cave_air and void_air as empty, matching Schematic."""
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import verify_lobby_region as region


def main():
    assert region.is_air_block("minecraft:air")
    assert region.is_air_block("minecraft:cave_air")
    assert region.is_air_block("minecraft:void_air")
    assert region.is_air_block("minecraft:cave_air[waterlogged=false]")
    assert not region.is_air_block("minecraft:stone")
    assert region.is_air_block(None)
    assert region.is_air_block("")

    y, filled = region.unpack_section({
        "Y": 1,
        "block_states": {"palette": [{"Name": "minecraft:cave_air"}]},
    })
    assert y == 1 and filled == [], filled

    # palette 3개 → 4비트. 0=cave_air, 1=void_air, 2=stone. 첫 칸만 stone.
    packed = 2 | (1 << 8)
    y, blocks = region.unpack_section({
        "Y": 4,
        "block_states": {
            "palette": [
                {"Name": "minecraft:cave_air"},
                {"Name": "minecraft:void_air"},
                {"Name": "minecraft:stone"},
            ],
            "data": [packed],
        },
    })
    assert y == 4, y
    assert blocks == [(0, "minecraft:stone")], blocks

    air = region.expected_blocks(1, 1, 1, ["minecraft:void_air"], [0], {(0, 0)})
    assert air == {}, air
    solid = region.expected_blocks(1, 1, 1, ["minecraft:stone"], [0], {(0, 0)})
    assert solid == {(0, 64, 0): "minecraft:stone"}, solid
    world = region.block_string({
        "Name": "minecraft:oak_fence",
        "Properties": {"north": "false", "east": "true"},
    })
    schem = region.canonical_block("minecraft:oak_fence[east=true,north=false]")
    assert world == schem == "minecraft:oak_fence[east=true,north=false]", (world, schem)
    assert region.canonical_block("minecraft:stone") == "minecraft:stone"
    assert region.canonical_block(world) == world

    print("verify_lobby_region_test PASSED")


if __name__ == "__main__":
    main()
