"""Build the offline choice bank from dictionary senses and existing audio metadata."""

import argparse
import json
import re
from dataclasses import dataclass
from pathlib import Path


ASSETS = Path(__file__).resolve().parents[1] / 'app' / 'src' / 'main' / 'assets'
STOP_WORDS = set('a an the to of in on for with into as or and is be someone something'.split())


@dataclass(frozen=True)
class Meaning:
    word: str
    sense: dict
    words: frozenset
    chinese: str


def edit_distance(left, right):
    previous = list(range(len(right) + 1))
    before_previous = previous
    for i, letter in enumerate(left, 1):
        current = [i]
        for j, other in enumerate(right, 1):
            cost = min(previous[j] + 1, current[j - 1] + 1, previous[j - 1] + (letter != other))
            if i > 1 and j > 1 and letter == right[j - 2] and left[i - 2] == other:
                cost = min(cost, before_previous[j - 2] + 1)
            current.append(cost)
        before_previous, previous = previous, current
    return previous[-1]


def same_family(a, b):
    short, long = sorted((a, b), key=len)
    suffix = long.removeprefix(short)
    return len(short) >= 4 and long.startswith(short) and (
        len(suffix) <= 3 or suffix in {'able', 'ible', 'ment', 'ness', 'tion', 'sion', 'ally', 'less'}
    )


def spelling_score(a, b):
    left, right = a.word, b.word
    width = max(len(left), len(right))
    prefix = next((i for i, pair in enumerate(zip(left, right)) if pair[0] != pair[1]), min(len(left), len(right)))
    suffix = next((i for i, pair in enumerate(zip(reversed(left), reversed(right))) if pair[0] != pair[1]), min(len(left), len(right)))
    return (0.55 * (1 - edit_distance(left, right) / width) + 0.05 * min(prefix, 4)
            + 0.1 * min(suffix, 3) / 3 + 0.15 * (1 - abs(len(left) - len(right)) / width)
            + 0.15 * (a.sense['part_of_speech'] == b.sense['part_of_speech']))


def overlap(a, b):
    return len(a & b) / max(1, len(a | b))


def overlaps_answer(a, b):
    return (a.sense['definition_en'].casefold() == b.sense['definition_en'].casefold()
            or overlap(a.words, b.words) >= 0.6
            or bool(a.chinese and b.chinese and (a.chinese in b.chinese or b.chinese in a.chinese)))


def distractors(target, pool):
    # Follow WordDrill's ordering: two spelling neighbors, one moderately related
    # definition, then prefer matching parts of speech. Compare English content words.
    eligible = [row for row in pool if row.word != target.word
                and not same_family(target.word, row.word) and not overlaps_answer(target, row)]
    scored = [(spelling_score(target, row), row) for row in eligible
              if abs(len(row.word) - len(target.word)) <= 4]
    near = [row for score, row in sorted(scored, key=lambda item: -item[0]) if score >= 0.4]
    related = sorted((row for row in eligible if 0.2 <= overlap(target.words, row.words) <= 0.5),
                     key=lambda row: abs(overlap(target.words, row.words) - 0.35))
    fallback = sorted(eligible, key=lambda row: (
        row.sense['part_of_speech'] != target.sense['part_of_speech'],
        row.word[0] != target.word[0], abs(len(row.word) - len(target.word))))
    chosen = []
    for row in near[:2] + related[:1] + fallback:
        if any(row.word == other.word or overlaps_answer(row, other) for other in chosen):
            continue
        chosen.append(row)
        if len(chosen) == 3:
            break
    return [row.sense['definition_en'] for row in chosen]


def target_in_example(word, example):
    forms = {word['word'].lower()}
    for value in (word.get('forms') or {}).values():
        if isinstance(value, str):
            forms.update(part.strip().lower() for part in value.split('/'))
    return next((match.group() for match in re.finditer(r"[A-Za-z]+(?:'[A-Za-z]+)?", example)
                 if match.group().lower() in forms), None)


def read_json(path):
    return json.loads(path.read_text(encoding='utf-8-sig'))


def build(words, previous):
    pool = [Meaning(word['word'].lower(), sense,
                    frozenset(re.findall('[a-z]+', sense['definition_en'].lower())) - STOP_WORDS,
                    re.sub(r'[^\u3400-\u9fff]', '', sense.get('definition_zh') or ''))
            for word in words for sense in word['senses'] if sense.get('definition_en')]
    examples = {sense['sense_id']: word for word in words for sense in word['senses']}
    previous_meanings = {row['senseId']: row for row in previous if row['type'] == 'MEANING'}
    audio_by_sense = {row['senseId']: row for row in previous if row['type'] == 'LISTENING'}
    questions = []
    for meaning in pool:
        sense = meaning.sense
        sense_id = sense['sense_id']
        word = examples[sense_id]
        old = previous_meanings.get(sense_id, {})
        for example in sense.get('examples', []):
            prompt = example.get('example_en') or ''
            target = old.get('target') if old.get('prompt') == prompt else None
            target = target or target_in_example(word, prompt)
            if target:
                break
        else:
            raise ValueError(f'{sense_id}: no example with a usable target word')

        options = [sense['definition_en'], *distractors(meaning, pool)]
        if len(options) != 4:
            raise ValueError(f'{sense_id}: fewer than three distinct distractors')
        row = dict(id=old.get('id', sense_id + '-M1'), senseId=sense_id, type='MEANING',
                   prompt=prompt, target=target, options=options, answer=0,
                   explanation=sense.get('usage_note') or sense['definition_en'])
        questions.append(row)
        audio = audio_by_sense.get(sense_id)
        if audio and audio.get('prompt') == prompt:
            questions.append(dict(row, id=audio['id'], type='LISTENING', audio=audio['audio']))
    return questions


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--words', type=Path, default=ASSETS / 'words3500_pilot30.json')
    parser.add_argument('--output', type=Path, default=ASSETS / 'questions.json')
    args = parser.parse_args()
    previous = read_json(args.output) if args.output.is_file() else []
    questions = build(read_json(args.words), previous)
    args.output.write_text(json.dumps(questions, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')
    print(f'{len(questions)} questions')


if __name__ == '__main__':
    main()
