#!/usr/bin/env python3
"""Verify Verset's flattened KJV assets against a pinned upstream JSON source.

This tool is intentionally dependency-free. It is a source/provenance check,
not a Bible interpretation tool and not a territorial copyright opinion.
"""
from __future__ import annotations

import argparse
import json
import re
import sys
from pathlib import Path
from typing import Any

SOURCE_COMMIT = "a9aa4e55afbb3e095f57e4b14cd1f22c5ee8d7c9"
EXPECTED_BOOKS = 66
EXPECTED_CHAPTERS = 1189
EXPECTED_VERSES = 31102


def read_json(path: Path) -> Any:
    with path.open("r", encoding="utf-8") as handle:
        return json.load(handle)


def source_filename(book_name: str) -> str:
    """Upstream files remove spaces and punctuation from the Books.json name."""
    stem = re.sub(r"[^A-Za-z0-9]", "", book_name)
    return stem + ".json"


def verify_assets(source_root: Path, assets_root: Path) -> dict[str, Any]:
    source_book_path = source_root / "Books.json"
    local_book_path = assets_root / "kjv_books.json"
    local_verse_path = assets_root / "kjv_verses.json"

    source_names = read_json(source_book_path)
    local_books = read_json(local_book_path)
    local_verses = read_json(local_verse_path)

    issues: list[str] = []
    book_metadata_mismatches: list[dict[str, Any]] = []
    chapter_sequence_errors: list[dict[str, Any]] = []
    verse_sequence_errors: list[dict[str, Any]] = []
    missing_source_files: list[str] = []

    if len(source_names) != EXPECTED_BOOKS:
        issues.append("upstream book count is not 66")
    if len(local_books) != EXPECTED_BOOKS:
        issues.append("local book count is not 66")
    if source_names != [book.get("name") for book in local_books]:
        issues.append("local book order/names differ from upstream Books.json")

    source_records: dict[tuple[int, int, int], str] = {}
    source_duplicates: list[tuple[int, int, int]] = []
    source_chapter_count = 0
    source_verse_count = 0

    for book_index, book_name in enumerate(source_names):
        source_path = source_root / source_filename(book_name)
        if not source_path.is_file():
            missing_source_files.append(str(source_path.name))
            continue

        document = read_json(source_path)
        if document.get("book") != book_name:
            book_metadata_mismatches.append({
                "bookIndex": book_index,
                "expectedBook": book_name,
                "sourceBook": document.get("book"),
            })

        chapters = document.get("chapters", [])
        source_chapter_count += len(chapters)
        local_book = local_books[book_index] if book_index < len(local_books) else {}
        try:
            local_chapter_count = int(local_book.get("chapters", -1))
        except (TypeError, ValueError):
            local_chapter_count = -1

        if local_book.get("index") != book_index or local_chapter_count != len(chapters):
            book_metadata_mismatches.append({
                "bookIndex": book_index,
                "book": book_name,
                "localIndex": local_book.get("index"),
                "expectedChapterCount": len(chapters),
                "localChapterCount": local_book.get("chapters"),
            })

        for chapter_index, chapter_record in enumerate(chapters, start=1):
            try:
                chapter_number = int(chapter_record["chapter"])
            except (KeyError, TypeError, ValueError):
                chapter_number = -1

            if chapter_number != chapter_index:
                chapter_sequence_errors.append({
                    "book": book_name,
                    "expectedChapter": chapter_index,
                    "actualChapter": chapter_record.get("chapter"),
                })

            for verse_index, verse_record in enumerate(chapter_record.get("verses", []), start=1):
                source_verse_count += 1
                try:
                    verse_number = int(verse_record["verse"])
                except (KeyError, TypeError, ValueError):
                    verse_number = -1

                if verse_number != verse_index:
                    verse_sequence_errors.append({
                        "book": book_name,
                        "chapter": chapter_number,
                        "expectedVerse": verse_index,
                        "actualVerse": verse_record.get("verse"),
                    })

                key = (book_index, chapter_number, verse_number)
                if key in source_records:
                    source_duplicates.append(key)
                else:
                    source_records[key] = verse_record.get("text", "")

    local_records: dict[tuple[int, int, int], str] = {}
    local_duplicates: list[tuple[int, int, int]] = []
    local_record_errors: list[dict[str, Any]] = []

    for row_index, row in enumerate(local_verses):
        try:
            book_index = int(row["bookIndex"])
            chapter_number = int(row["chapter"])
            verse_number = int(row["verse"])
            book_name = str(row["book"])
            text = row["text"]
        except (KeyError, TypeError, ValueError):
            local_record_errors.append({"rowIndex": row_index, "reason": "missing or invalid fields"})
            continue

        if not isinstance(text, str):
            local_record_errors.append({"rowIndex": row_index, "reason": "verse text is not a string"})
            continue
        if not (0 <= book_index < len(local_books)) or local_books[book_index].get("name") != book_name:
            local_record_errors.append({
                "rowIndex": row_index,
                "reason": "book index/name mismatch",
                "bookIndex": book_index,
                "book": book_name,
            })
            continue

        key = (book_index, chapter_number, verse_number)
        if key in local_records:
            local_duplicates.append(key)
        else:
            local_records[key] = text

    missing = [key for key in source_records if key not in local_records]
    extra = [key for key in local_records if key not in source_records]
    text_differences = [
        {
            "key": key,
            "sourceText": source_records[key],
            "localText": local_records[key],
        }
        for key in source_records.keys() & local_records.keys()
        if source_records[key] != local_records[key]
    ]

    if missing_source_files:
        issues.append("one or more upstream book files are missing")
    if book_metadata_mismatches:
        issues.append("book identity or chapter metadata differs")
    if chapter_sequence_errors:
        issues.append("upstream chapter labels are not contiguous")
    if verse_sequence_errors:
        issues.append("upstream verse labels are not contiguous")
    if local_record_errors:
        issues.append("local verse records contain invalid fields")
    if source_duplicates or local_duplicates:
        issues.append("duplicate verse identity keys were found")
    if missing or extra or text_differences:
        issues.append("local verse records do not exactly match the pinned source")
    if source_chapter_count != EXPECTED_CHAPTERS:
        issues.append("upstream chapter count is not 1,189")
    if source_verse_count != EXPECTED_VERSES:
        issues.append("upstream verse count is not 31,102")
    if len(local_verses) != EXPECTED_VERSES:
        issues.append("local verse record count is not 31,102")

    return {
        "ok": not issues,
        "sourceCommit": SOURCE_COMMIT,
        "sourceBooks": len(source_names),
        "localBooks": len(local_books),
        "sourceChapters": source_chapter_count,
        "sourceVerses": source_verse_count,
        "localVerseRows": len(local_verses),
        "uniqueSourceVerseKeys": len(source_records),
        "uniqueLocalVerseKeys": len(local_records),
        "missingRecords": len(missing),
        "extraRecords": len(extra),
        "duplicateSourceKeys": len(source_duplicates),
        "duplicateLocalKeys": len(local_duplicates),
        "textDifferences": len(text_differences),
        "missingSourceFiles": missing_source_files,
        "bookMetadataMismatches": book_metadata_mismatches[:20],
        "chapterSequenceErrors": chapter_sequence_errors[:20],
        "verseSequenceErrors": verse_sequence_errors[:20],
        "localRecordErrors": local_record_errors[:20],
        "sampleTextDifferences": text_differences[:10],
        "issues": issues,
    }


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--source-root", required=True, type=Path)
    parser.add_argument("--assets-root", required=True, type=Path)
    args = parser.parse_args()

    try:
        report = verify_assets(args.source_root, args.assets_root)
    except (OSError, json.JSONDecodeError, KeyError, TypeError) as error:
        print(json.dumps({"ok": False, "error": str(error)}, indent=2))
        return 2

    print(json.dumps(report, indent=2, ensure_ascii=False))
    return 0 if report["ok"] else 1


if __name__ == "__main__":
    raise SystemExit(main())
