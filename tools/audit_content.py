#!/usr/bin/env python3
"""WordNext 非 UI 内容质检：默认校验原始词库与题库 JSON，输出定位到 ID 的中文诊断。"""
from __future__ import annotations

import argparse
import json
import re
import sys
import wave
from collections import Counter, defaultdict
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / "app" / "src" / "main" / "assets"
WORDS_FILE = ASSETS / "words3500_pilot30.json"
QUESTIONS_FILE = ASSETS / "questions.json"
TYPES = ("MEANING", "LISTENING")
BLANK = "____"
SENSE_FIELDS = ("part_of_speech", "definition_en", "definition_zh")
EXAMPLE_FIELDS = ("example_en", "example_zh")
PHRASE_FIELDS = ("phrase_en", "definition_en", "definition_zh", "example_en", "example_zh")

ERRORS, WARNINGS, STATS = [], [], Counter()

def fail(loc, msg):
    ERRORS.append((loc, msg))

def warn(loc, msg):
    WARNINGS.append((loc, msg))

def check(condition, loc, msg):
    if not condition:
        fail(loc, msg)

def is_text(value):
    return isinstance(value, str) and bool(value.strip())

def as_list(obj, key):
    value = obj.get(key)
    return value if isinstance(value, list) else []

def read_json(path):
    if not path.is_file():
        fail(path.name, "文件不存在：%s" % path)
        return None
    try:
        return json.loads(path.read_text(encoding="utf-8"))
    except (OSError, UnicodeDecodeError, json.JSONDecodeError) as exc:
        fail(path.name, "JSON 解析失败：%s" % exc)
        return None

def need_fields(obj, fields, loc):
    for field in fields:
        check(is_text(obj.get(field)), loc, "缺少 %s 或为空" % field)

def claim_id(seen, value, loc, label):
    if not is_text(value):
        fail(loc, "缺少 %s" % label)
        return None
    check(value not in seen, value, "%s 重复：%s" % (label, value))
    seen.add(value)
    return value

def check_children(items, fields, id_field, name, parent, seen):
    """校验子对象列表的 ID 唯一与必填字段，返回 [(定位, ID, 对象)]。"""
    found = []
    for index, child in enumerate(items):
        loc = "%s/%s[%d]" % (parent, name, index)
        if not isinstance(child, dict):
            fail(loc, "%s 应为对象" % name)
            continue
        cid = claim_id(seen, child.get(id_field), loc, id_field)
        loc = cid or loc
        STATS[name] += 1
        need_fields(child, fields, loc)
        found.append((loc, cid, child))
    return found

def check_words():
    data = read_json(WORDS_FILE)
    if data is None:
        return None
    if not isinstance(data, list):
        fail(WORDS_FILE.name, "顶层应为 JSON 数组")
        return None
    seen, sense_ids = set(), set()
    for index, item in enumerate(data):
        loc = "words[%d]" % index
        if not isinstance(item, dict):
            fail(loc, "词条应为对象")
            continue
        loc = claim_id(seen, item.get("word_id"), loc, "word_id") or loc
        word = item.get("word") if is_text(item.get("word")) else ""
        check(bool(word), loc, "缺少 word 或为空")
        STATS["词条"] += 1
        senses = as_list(item, "senses")
        check(bool(senses), loc, "senses 缺失或为空")
        for sloc, sid, sense in check_children(senses, SENSE_FIELDS, "sense_id", "义项", loc, seen):
            if sid:
                sense_ids.add(sid)
            definition = sense.get("definition_en")
            if word and is_text(definition) and re.search(
                    r"\b%s\b" % re.escape(word.strip().lower()), definition.lower()):
                warn(sloc, "definition_en 出现词头自指：%s" % word)
            examples = as_list(sense, "examples")
            check(bool(examples), sloc, "examples 缺失或为空")
            check_children(examples, EXAMPLE_FIELDS, "example_id", "例句", sloc, seen)
        phrases = as_list(item, "phrases")
        if not phrases:
            warn(loc, "phrases 缺失或为空")
        check_children(phrases, PHRASE_FIELDS, "phrase_id", "短语", loc, seen)
    return sense_ids

def check_audio(audio, loc):
    if audio.startswith(("http://", "https://")):
        return
    path = (ASSETS / audio.replace("\\", "/")).resolve()
    try:
        path.relative_to(ASSETS.resolve())
    except ValueError:
        fail(loc, "audio 路径越出 assets 目录：%s" % audio)
        return
    if not path.is_file() or path.stat().st_size == 0:
        fail(loc, "audio 文件不存在或为空：%s" % audio)
        return
    try:
        if path.suffix.lower() == ".ogg":
            with path.open("rb") as stream:
                header = stream.read(512)
            check(header.startswith(b"OggS") and b"\x01vorbis" in header, loc,
                  "audio 不是有效的 Ogg Vorbis：%s" % audio)
            return
        with wave.open(str(path), "rb") as reader:
            check(reader.getnframes() > 0 and reader.getframerate() > 0, loc,
                  "audio 无有效音频帧：%s" % audio)
    except (wave.Error, EOFError, OSError) as exc:
        fail(loc, "audio 不是有效 WAV：%s（%s）" % (audio, exc))

def check_questions(sense_ids):
    data = read_json(QUESTIONS_FILE)
    if data is None:
        return
    if not isinstance(data, list):
        fail(QUESTIONS_FILE.name, "顶层应为 JSON 数组")
        return
    known = sense_ids is not None
    sense_ids = sense_ids or set()
    seen, covered = set(), defaultdict(set)
    for index, question in enumerate(data):
        loc = "questions[%d]" % index
        if not isinstance(question, dict):
            fail(loc, "题目应为对象")
            continue
        STATS["题目"] += 1
        loc = claim_id(seen, question.get("id"), loc, "id") or loc
        qtype = question.get("type")
        check(qtype in TYPES, loc, "type 非法：%r" % (qtype,))
        qtype = qtype if qtype in TYPES else None
        if qtype:
            STATS["题型 " + qtype] += 1
        sid = question.get("senseId")
        check(is_text(sid), loc, "缺少 senseId")
        if is_text(sid) and known:
            check(sid in sense_ids, loc, "senseId 引用不存在的义项：%s" % sid)
            if sid in sense_ids and qtype:
                covered[sid].add(qtype)
        prompt = question.get("prompt") if is_text(question.get("prompt")) else ""
        check(bool(prompt), loc, "prompt 缺失或为空")
        target = question.get("target")
        check(target is None or is_text(target), loc, "target 应为非空字符串")
        target = target if is_text(target) else None
        if qtype in ("MEANING", "LISTENING"):
            check(target is not None, loc, "%s 题必须提供 target" % qtype)
            if target:
                check(target.lower() in prompt.lower(), loc,
                      "%s 题 prompt 未包含 target：%s" % (qtype, target))
        elif qtype in ("CONTEXT", "COLLOCATION"):
            blanks = prompt.count(BLANK)
            check(blanks == 1, loc, "%s 题 prompt 应恰有 1 个 %s，实际 %d 个" % (qtype, BLANK, blanks))
        check(is_text(question.get("explanation")), loc, "缺少 explanation 或为空")
        options = question.get("options")
        valid = isinstance(options, list)
        check(valid, loc, "options 缺失或不是数组")
        options = options if valid else []
        if valid:
            check(len(options) == 4, loc, "options 必须为 4 项，实际 %d 项" % len(options))
            texts = []
            for k, option in enumerate(options):
                if is_text(option):
                    texts.append(option.strip())
                else:
                    fail(loc, "options[%d] 为空或不是字符串" % k)
            check(len(set(texts)) == len(texts), loc, "options 存在重复选项")
        answer = question.get("answer")
        is_int = isinstance(answer, int) and not isinstance(answer, bool)
        check(is_int, loc, "answer 应为从 0 开始的整数")
        if is_int and valid:
            check(0 <= answer < len(options), loc,
                  "answer=%d 越界（共 %d 个选项）" % (answer, len(options)))
        audio = question.get("audio")
        if qtype == "LISTENING":
            check(is_text(audio), loc, "LISTENING 题缺少 audio")
            if is_text(audio):
                check_audio(audio, loc)
        else:
            check(not is_text(audio), loc, "非 LISTENING 题不应包含 audio")
    for qtype in TYPES:
        check(STATS["题型 " + qtype] > 0, QUESTIONS_FILE.name, "%s 类题目为空" % qtype)
    if known:
        for sid in sorted(sense_ids):
            check("MEANING" in covered.get(sid, ()), sid, "该义项缺少 MEANING 题")

def main(argv=None):
    parser = argparse.ArgumentParser(description="WordNext 题库内容质检（非 UI）")
    parser.add_argument("--words-only", action="store_true", help="仅校验原始词库文件")
    args = parser.parse_args(argv)
    sense_ids = check_words()
    if not args.words_only:
        check_questions(sense_ids)
    for loc, msg in ERRORS:
        print("[错误] %s：%s" % (loc, msg))
    for loc, msg in WARNINGS:
        print("[警告] %s：%s" % (loc, msg))
    print("统计：词条 %d，义项 %d，例句 %d，短语 %d" % (
        STATS["词条"], STATS["义项"], STATS["例句"], STATS["短语"]))
    if not args.words_only:
        print("统计：题目 %d 道（%s）" % (STATS["题目"], "，".join(
            "%s %d 道" % (qtype, STATS["题型 " + qtype]) for qtype in TYPES)))
    print("共 %d 个错误，%d 个警告" % (len(ERRORS), len(WARNINGS)))
    return 1 if ERRORS else 0

if __name__ == "__main__":
    sys.exit(main())
