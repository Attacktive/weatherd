"""Select Google Play notes from a promotion override, tagged bumps, or generated English."""

import argparse
import json
import os
import re
import subprocess
import sys
from pathlib import Path


BASE_LANGUAGES = ("en-US", "it-IT")
LANGUAGES = (*BASE_LANGUAGES, "de-DE", "es-ES", "fr-FR", "ja-JP", "ko-KR", "pt-BR", "pt-PT", "ru-RU", "tr-TR", "zh-CN")
# An unclosed block must not consume siblings up to a later block of the same language.
BLOCK = re.compile(r"<([a-z]{2}-[A-Z]{2})>((?:(?!<\1>).)*?)</\1>", re.DOTALL)
LOCALE_TAG = re.compile(r"</?[a-zA-Z]{2,3}(?:[-_][a-zA-Z0-9]{1,8})*>")
LIMIT = 500
GENERATOR = Path(__file__).resolve().parents[1] / "release-notes.sh"


def enabled_languages():
	additional = os.environ.get("PLAY_ADDITIONAL_LOCALES", "").strip()
	if not additional:
		return BASE_LANGUAGES

	enabled = {tag.strip() for tag in additional.split(",")}
	if not enabled.issubset(LANGUAGES):
		raise SystemExit("PLAY_ADDITIONAL_LOCALES must contain comma-separated supported Play language tags")

	return (*BASE_LANGUAGES, *enabled)


def valid_block(body, language, text):
	return language in LANGUAGES and 0 < len(text) <= LIMIT and not LOCALE_TAG.search(text) and body.count(f"<{language}>") == 1 and body.count(f"</{language}>") == 1


def check_between_blocks(text, strict):
	if strict and text.strip():
		raise SystemExit("Invalid PLAY_RELEASE_NOTES: expected only localized blocks")

	for language in re.findall(r"</?([a-z]{2}-[A-Z]{2})>", text):
		print(f"Ignoring unmatched {language} release note tag", file=sys.stderr)


def localized_blocks(body, *, strict=False):
	notes = {}
	end = 0
	for match in BLOCK.finditer(body):
		check_between_blocks(body[end:match.start()], strict)
		end = match.end()
		language = match[1]
		text = match[2].strip()
		if not valid_block(body, language, text):
			if strict:
				raise SystemExit(f"Invalid PLAY_RELEASE_NOTES block for {language}")

			print(f"Ignoring invalid or oversized {language} release notes", file=sys.stderr)
			continue

		notes[language] = text

	check_between_blocks(body[end:], strict)

	return notes


def git(*args):
	return subprocess.check_output(["git", *args], text=True)


def tagged_notes(previous, target):
	ref = f"refs/tags/{target}"
	if not previous:
		return [localized_blocks(git("log", "-1", "--format=%b", ref, "--"))]

	# Keep tagged commits with empty bodies: a missing translation invalidates the entire range for that language.
	history = git("log", "--first-parent", "--decorate=short", "--decorate-refs=refs/tags/*", "--format=%D%x00%b", "-z", f"refs/tags/{previous}..{ref}", "--")
	fields = iter(history.split("\0"))

	return [localized_blocks(body) for refs, body in zip(fields, fields) if re.search(r"(?:^|, )tag: [0-9]+\.[0-9]+\.[0-9]+(?:, |$)", refs)]


def unique_lines(releases, language):
	return dict.fromkeys(line.strip() for release in releases for line in release[language].splitlines() if line.strip())


def fit_lines(lines, language):
	result = []
	remaining = LIMIT
	for line in lines:
		if len(line) > remaining:
			print(f"::warning::Shortened {language} release notes to fit Google Play’s {LIMIT}-character limit.", file=sys.stderr)
			if not result:
				return line[:LIMIT - 1].rstrip() + "…"

			break

		result.append(line)
		remaining -= len(line) + 1

	return "\n".join(result)


def select_notes(previous, target, override):
	enabled = enabled_languages()
	notes = localized_blocks(override, strict=True)
	releases = tagged_notes(previous, target)
	for language in LANGUAGES:
		if language not in enabled:
			if language in notes or any(language in release for release in releases):
				print(f"Skipping {language}: Play listing not enabled for release notes", file=sys.stderr)

			continue

		if language in notes or not releases or not all(language in release for release in releases):
			continue

		if previous:
			notes[language] = fit_lines(unique_lines(releases, language), language)
		else:
			notes[language] = releases[0][language]

	if "en-US" not in notes:
		generated = subprocess.check_output(["bash", GENERATOR, previous, target], text=True)
		notes["en-US"] = fit_lines(generated.splitlines(), "en-US")

	return {language: notes[language] for language in LANGUAGES if language in enabled and language in notes}


def main():
	parser = argparse.ArgumentParser(description=__doc__)
	parser.add_argument("mode", choices=("beta", "production"))
	parser.add_argument("previous", nargs="?", default="")
	parser.add_argument("target")
	args = parser.parse_args()
	if args.mode == "beta":
		notes = select_notes("", args.target, "")
		directory = Path("whatsnew")
		directory.mkdir(exist_ok=True)
		for path in directory.glob("whatsnew-*"):
			if path.is_file() and path.name.removeprefix("whatsnew-") not in notes:
				path.unlink()

		for language, text in notes.items():
			(directory / f"whatsnew-{language}").write_text(text, encoding="utf-8")
	else:
		notes = select_notes(args.previous, args.target, os.environ.get("PLAY_RELEASE_NOTES", ""))
		print(json.dumps([{"language": language, "text": text} for language, text in notes.items()], ensure_ascii=False))


if __name__ == "__main__":
	main()
