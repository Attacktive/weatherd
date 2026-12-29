"""Select Google Play notes from a promotion override, tagged bumps, or generated English."""

import argparse
import json
import os
import re
import subprocess
import sys
from pathlib import Path


LANGUAGES = ("en-US", "it-IT")
LIMIT = 500
GENERATOR = Path(__file__).resolve().parents[1] / "release-notes.sh"


def localized_blocks(body):
	notes = {}
	for language in LANGUAGES:
		opening = f"<{language}>"
		closing = f"</{language}>"
		tag_counts = body.count(opening), body.count(closing)
		if tag_counts == (0, 0):
			continue

		match = re.search(f"{opening}([^<>]*){closing}", body)
		text = match.group(1).strip() if match else ""
		if not text or len(text) > LIMIT or tag_counts != (1, 1):
			print(f"Ignoring invalid or oversized {language} release notes", file=sys.stderr)
			continue

		notes[language] = text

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
	notes = localized_blocks(override)
	releases = tagged_notes(previous, target)
	for language in LANGUAGES:
		if language in notes or not releases or not all(language in release for release in releases):
			continue

		if previous:
			notes[language] = fit_lines(unique_lines(releases, language), language)
		else:
			notes[language] = releases[0][language]

	if "en-US" not in notes:
		generated = subprocess.check_output(["bash", GENERATOR, previous, target], text=True)
		notes["en-US"] = fit_lines(generated.splitlines(), "en-US")

	return notes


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
		for language in LANGUAGES:
			path = directory / f"whatsnew-{language}"
			if language in notes:
				path.write_text(notes[language], encoding="utf-8")
			else:
				path.unlink(missing_ok=True)
	else:
		notes = select_notes(args.previous, args.target, os.environ.get("PLAY_RELEASE_NOTES", ""))
		print(json.dumps([{"language": language, "text": text} for language, text in notes.items()], ensure_ascii=False))


if __name__ == "__main__":
	main()
