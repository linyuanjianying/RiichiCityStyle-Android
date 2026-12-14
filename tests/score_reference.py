"""Generate repeatable closed-hand score cases for ScoreTest reference. Requires mahjong==1.4.0."""
from random import Random
from mahjong.hand_calculating.hand import HandCalculator
from mahjong.hand_calculating.hand_config import HandConfig, OptionalRules
from mahjong.tile import TilesConverter


def cases(count=2000):
    rng = Random(20261214)
    calc = HandCalculator()
    rules = OptionalRules(has_double_yakuman=False, has_open_tanyao=True)
    for i in range(count):
        while True:
            if i % 10 == 0:
                tiles = rng.sample(range(34), 7) * 2
            else:
                tiles = [rng.randrange(34)] * 2
                for _ in range(4):
                    if rng.randrange(3) == 0:
                        tiles.extend([rng.randrange(34)] * 3)
                    else:
                        start = rng.randrange(3) * 9 + rng.randrange(7)
                        tiles.extend(range(start, start + 3))
            if max(tiles.count(t) for t in set(tiles)) <= 4:
                break
        rng.shuffle(tiles)
        counts = [tiles.count(t) for t in range(34)]
        ids = TilesConverter.to_136_array(counts)
        win = next(t for t in ids if t // 4 == tiles[-1])
        marker = rng.choice([t for t in range(34) if counts[t] < 4])
        seat, wind = rng.randrange(4), rng.randrange(2)
        for tsumo in (0, 1):
            for reach in (0, 1):
                cfg = HandConfig(player_wind=27 + seat, round_wind=27 + wind,
                                 is_tsumo=bool(tsumo), is_riichi=bool(reach), options=rules)
                ref = calc.estimate_hand_value(ids, win, dora_indicators=[marker * 4 + 3], config=cfg)
                if ref.error:
                    assert ref.error == 'no_yaku', ref.error
                yield [*tiles, seat, wind, tsumo, reach, marker,
                       ref.cost['total'] if ref.cost else 0, ref.han or 0, ref.fu or 0]


if __name__ == '__main__':
    for case in cases():
        print(*case)
