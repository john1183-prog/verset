#!/usr/bin/env python3
"""Verify the pinned KJV cross-reference pack against the bundled KJV corpus."""

from __future__ import annotations

import argparse
import hashlib
import json
import re
import unicodedata
from pathlib import Path


def git_blob_sha1(payload: bytes) -> str:
    header = f"blob {len(payload)}\0".encode("ascii")
    return hashlib.sha1(header + payload).hexdigest()


def word_tokens(value: str) -> list[str]:
    normalized = unicodedata.normalize("NFKD", value).casefold()
    normalized = "".join(
        character
        for character in normalized
        if unicodedata.category(character) != "Mn"
    )
    return re.findall(r"[^\W_]+", normalized, flags=re.UNICODE)


def count_token_sequence(haystack: list[str], needle: list[str]) -> int:
    if not needle or len(needle) > len(haystack):
        return 0
    count = 0
    last_start = len(haystack) - len(needle)
    for start in range(last_start + 1):
        if haystack[start : start + len(needle)] == needle:
            count += 1
    return count


def parse_reference_group(
    reference: str,
    book_index_by_abbreviation: dict[str, int],
) -> tuple[int, int, str, list[int]]:
    match = re.fullmatch(r"(.+?)\s+(\d+):(.+)", reference.strip())
    if not match:
        raise ValueError(f"Malformed target reference: {reference!r}")

    abbreviation, chapter_text, verse_spec = match.groups()
    if abbreviation not in book_index_by_abbreviation:
        raise ValueError(f"Unknown book abbreviation: {abbreviation!r}")

    chapter = int(chapter_text)
    if chapter < 1:
        raise ValueError(f"Invalid chapter in reference: {reference!r}")

    expanded: list[int] = []
    normalized_parts: list[str] = []
    for raw_part in verse_spec.split(","):
        part = raw_part.strip()
        range_match = re.fullmatch(r"(\d+)(?:-(\d+))?", part)
        if not range_match:
            raise ValueError(f"Malformed verse range in reference: {reference!r}")
        first = int(range_match.group(1))
        last = int(range_match.group(2) or first)
        if first < 1 or last < first:
            raise ValueError(f"Invalid verse range in reference: {reference!r}")
        expanded.extend(range(first, last + 1))
        normalized_parts.append(str(first) if first == last else f"{first}-{last}")

    if not expanded:
        raise ValueError(f"Empty target reference: {reference!r}")

    return (
        book_index_by_abbreviation[abbreviation],
        chapter,
        ",".join(normalized_parts),
        expanded,
    )


def verify(assets_root: Path, source_root: Path) -> dict[str, int | str]:
    manifest_path = assets_root / "resource_packs" / "kjv_crossreferences_manifest.json"
    manifest = json.loads(manifest_path.read_text(encoding="utf-8"))

    source = manifest["source"]
    expected_commit = "1235f5c20924b122b67569a0bc767dba301d4e8c"
    expected_repository = "https://github.com/CrossReferences-org/bible-cross-references"
    expected_data_path = "tsv/crossreferences_kjv.tsv"
    expected_book_map_path = "json/bible_books.json"
    expected_raw_url = (
        "https://raw.githubusercontent.com/CrossReferences-org/bible-cross-references/"
        f"{expected_commit}/{expected_data_path}"
    )
    if source["commit"] != expected_commit:
        raise ValueError("Cross-reference source revision is not the approved pinned commit")
    if source["repository"] != expected_repository:
        raise ValueError("Cross-reference repository does not match the reviewed source")
    if source["dataFile"] != expected_data_path or source["bookMapFile"] != expected_book_map_path:
        raise ValueError("Cross-reference source file paths differ from the reviewed manifest")
    if source["rawDataUrl"] != expected_raw_url:
        raise ValueError("Cross-reference download URL is not pinned to the approved commit")
    if manifest["license"]["id"] != "CC-BY-4.0":
        raise ValueError("Unexpected cross-reference dataset licence identifier")
    licence_notice = assets_root / manifest["license"]["noticeAsset"]
    if not licence_notice.is_file() or "Creative Commons Attribution 4.0" not in licence_notice.read_text(
        encoding="utf-8"
    ):
        raise ValueError("The bundled CC BY 4.0 licence notice is missing or incomplete")
    data_path = source_root / source["dataFile"]
    book_map_path = source_root / source["bookMapFile"]
    data_bytes = data_path.read_bytes()
    book_map_bytes = book_map_path.read_bytes()

    if len(data_bytes) != source["dataFileSizeBytes"]:
        raise ValueError("Cross-reference TSV byte length does not match manifest")
    if hashlib.sha256(data_bytes).hexdigest() != source["dataFileSha256"]:
        raise ValueError("Cross-reference TSV SHA-256 does not match manifest")
    if git_blob_sha1(data_bytes) != source["dataFileGitBlobSha"]:
        raise ValueError("Cross-reference TSV Git blob SHA does not match manifest")
    if len(book_map_bytes) != source["bookMapSizeBytes"]:
        raise ValueError("Book-map byte length does not match manifest")
    if git_blob_sha1(book_map_bytes) != source["bookMapGitBlobSha"]:
        raise ValueError("Book-map Git blob SHA does not match manifest")

    source_books = json.loads(book_map_bytes.decode("utf-8"))
    manifest_book_map = manifest["bookMap"]
    expected_book_map = [
        {"abbreviation": item["abbreviation_eng"], "name": item["name_eng"]}
        for item in source_books
    ]
    if manifest_book_map != expected_book_map:
        raise ValueError("Embedded book abbreviation map differs from pinned source")

    kjv_books = json.loads((assets_root / "kjv_books.json").read_text(encoding="utf-8"))
    kjv_verses = json.loads((assets_root / "kjv_verses.json").read_text(encoding="utf-8"))
    book_index_by_name = {book["name"]: book["index"] for book in kjv_books}
    book_index_by_abbreviation: dict[str, int] = {}
    for item in manifest_book_map:
        name = item["name"]
        if name not in book_index_by_name:
            raise ValueError(f"Source book {name!r} is not in the bundled KJV canon")
        book_index_by_abbreviation[item["abbreviation"]] = book_index_by_name[name]

    verse_text: dict[tuple[int, int, int], str] = {}
    for item in kjv_verses:
        key = (int(item["bookIndex"]), int(item["chapter"]), int(item["verse"]))
        if key in verse_text:
            raise ValueError(f"Duplicate bundled KJV verse identity: {key}")
        verse_text[key] = item["text"]

    if len(verse_text) != 31_102:
        raise ValueError(f"Expected 31,102 bundled KJV verses, found {len(verse_text)}")

    raw_rows = 0
    unique_rows = 0
    unique_source_verses: set[tuple[int, int, int]] = set()
    unique_target_nodes: set[tuple[int, int, str]] = set()
    seen_source_rows: set[tuple[str, str, str, str, str]] = set()
    missing_source_verses = 0
    invalid_target_verses = 0
    anchor_matches = 0
    anchor_unmatched = 0
    anchor_multiple_occurrences = 0
    duplicate_target_groups = 0
    edge_count = 0
    expanded_target_count = 0

    lines = data_bytes.decode("utf-8").splitlines()
    if not lines or lines[0].split("\t") != ["book", "chapter", "verse", "anchor", "references"]:
        raise ValueError("Unexpected cross-reference TSV header")

    for line_number, line in enumerate(lines[1:], start=2):
        fields = line.split("\t")
        if len(fields) != 5:
            raise ValueError(f"TSV line {line_number} has {len(fields)} fields, expected 5")
        abbreviation, chapter_text, verse_text_value, anchor, references = fields
        if abbreviation not in book_index_by_abbreviation:
            raise ValueError(f"Unknown source book abbreviation on line {line_number}")
        source_book_index = book_index_by_abbreviation[abbreviation]
        chapter = int(chapter_text)
        verse_number = int(verse_text_value)
        source_key = (source_book_index, chapter, verse_number)
        source_verse_text = verse_text.get(source_key)
        if source_verse_text is None:
            missing_source_verses += 1
        else:
            unique_source_verses.add(source_key)
            occurrences = count_token_sequence(word_tokens(source_verse_text), word_tokens(anchor))
            if occurrences:
                anchor_matches += 1
            else:
                anchor_unmatched += 1
            if occurrences > 1:
                anchor_multiple_occurrences += 1

        raw_rows += 1
        signature = (abbreviation, chapter_text, verse_text_value, anchor, references)
        if signature in seen_source_rows:
            continue
        seen_source_rows.add(signature)
        unique_rows += 1

        seen_targets_in_row: set[tuple[int, int, str]] = set()
        for reference in references.split("|"):
            try:
                target_book_index, target_chapter, target_spec, expanded_verses = (
                    parse_reference_group(reference, book_index_by_abbreviation)
                )
            except ValueError as error:
                raise ValueError(f"TSV line {line_number}: {error}") from error

            target_key = (target_book_index, target_chapter, target_spec)
            unique_target_nodes.add(target_key)
            if target_key in seen_targets_in_row:
                duplicate_target_groups += 1
                continue
            seen_targets_in_row.add(target_key)
            edge_count += 1
            expanded_target_count += len(expanded_verses)
            for target_verse in expanded_verses:
                if (target_book_index, target_chapter, target_verse) not in verse_text:
                    invalid_target_verses += 1

    expected = manifest["coverage"]
    transformation = manifest["transformation"]
    validation = manifest["validation"]
    report = {
        "rawSourceRecords": raw_rows,
        "uniqueSourceRecords": unique_rows,
        "uniqueSourceVerses": len(unique_source_verses),
        "uniqueTargetReferenceGroups": len(unique_target_nodes),
        "directedEdgesAfterDeduplication": edge_count,
        "expandedTargetVerseReferencesAfterDeduplication": expanded_target_count,
        "missingSourceVerses": missing_source_verses,
        "invalidTargetVerses": invalid_target_verses,
        "sourceAnchorTokenSequenceMatches": anchor_matches,
        "sourceAnchorTokenSequenceUnmatched": anchor_unmatched,
        "sourceAnchorMultipleOccurrences": anchor_multiple_occurrences,
        "exactDuplicateSourceRowsRemoved": raw_rows - unique_rows,
        "duplicateTargetGroupsWithinSourceRowRemoved": duplicate_target_groups,
        "totalNodes": unique_rows + len(unique_target_nodes),
        "totalEdges": edge_count,
        "dataFileSha256": hashlib.sha256(data_bytes).hexdigest(),
    }

    expected_values = {
        "rawSourceRecords": expected["rawSourceRecords"],
        "uniqueSourceRecords": expected["uniqueSourceRecords"],
        "uniqueSourceVerses": expected["uniqueSourceVerses"],
        "uniqueTargetReferenceGroups": expected["uniqueTargetReferenceGroups"],
        "directedEdgesAfterDeduplication": expected["directedEdgesAfterDeduplication"],
        "expandedTargetVerseReferencesAfterDeduplication": expected[
            "expandedTargetVerseReferencesAfterDeduplication"
        ],
        "missingSourceVerses": validation["missingSourceVerses"],
        "invalidTargetVerses": validation["invalidTargetVerses"],
        "sourceAnchorTokenSequenceMatches": validation["sourceAnchorTokenSequenceMatches"],
        "sourceAnchorTokenSequenceUnmatched": validation["sourceAnchorTokenSequenceUnmatched"],
        "sourceAnchorMultipleOccurrences": validation["sourceAnchorMultipleOccurrences"],
        "exactDuplicateSourceRowsRemoved": transformation["exactDuplicateSourceRowsRemoved"],
        "duplicateTargetGroupsWithinSourceRowRemoved": transformation[
            "duplicateTargetGroupsWithinSourceRowRemoved"
        ],
        "totalNodes": transformation["totalNodes"],
        "totalEdges": transformation["totalEdges"],
        "dataFileSha256": source["dataFileSha256"],
    }
    if report != expected_values:
        differences = {
            key: {"expected": expected_values[key], "actual": report.get(key)}
            for key in expected_values
            if report.get(key) != expected_values[key]
        }
        raise ValueError(f"Cross-reference verification mismatch: {differences}")

    return report


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--assets-root", type=Path, default=Path("app/src/main/assets"))
    parser.add_argument("--source-root", type=Path, default=Path(".ci/crossreferences-source"))
    args = parser.parse_args()
    print(json.dumps(verify(args.assets_root, args.source_root), indent=2, sort_keys=True))


if __name__ == "__main__":
    main()
