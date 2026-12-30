import json
import os
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path


SCRIPT = Path(__file__).with_name("play_notes.py").resolve()
TRAILER = "Co-authored-by: Contributor <contributor@example.org>"


class PlayNotesTest(unittest.TestCase):
	def setUp(self):
		directory = tempfile.TemporaryDirectory()
		self.addCleanup(directory.cleanup)
		self.root = Path(directory.name)
		# Make GitHub unavailable so the existing generator uses the real commit subjects offline.
		gh = self.root / "gh"
		gh.write_text("#!/bin/sh\nexit 1\n")
		gh.chmod(0o755)
		self.environment = dict(os.environ, PATH=f"{self.root}{os.pathsep}{os.environ['PATH']}", GITHUB_REPOSITORY="test/weatherd", PLAY_RELEASE_NOTES="")
		self.environment.pop("PLAY_ADDITIONAL_LOCALES", None)
		self.git("init", "-q")
		self.git("config", "user.name", "Tester")
		self.git("config", "user.email", "tester@example.org")
		self.bump("1.0.0", "<en-US>Already published</en-US>")

	def git(self, *args):
		subprocess.run(["git", *args], cwd=self.root, check=True, capture_output=True)

	def commit(self, subject, body=""):
		self.git("-c", "commit.gpgsign=false", "commit", "-q", "--allow-empty", "-m", subject, "-m", body)

	def bump(self, version, body):
		self.commit(f"chore: bump version to {version}", body)
		self.git("-c", "tag.gpgSign=false", "tag", version)

	def notes(self, mode, target, override="", previous="1.0.0"):
		environment = dict(self.environment, PLAY_RELEASE_NOTES=override)
		args = [sys.executable, SCRIPT, mode]
		if mode == "production":
			args.append(previous)

		result = subprocess.run([*args, target], cwd=self.root, env=environment, text=True, capture_output=True)
		self.assertEqual(result.returncode, 0, result.stderr)

		self.diagnostics = result.stderr

		if mode == "beta":
			return {file.name: file.read_text() for file in (self.root / "whatsnew").iterdir()}

		return {entry["language"]: entry["text"] for entry in json.loads(result.stdout)}

	def test_all_listings_preserve_comparisons_and_order_after_override(self):
		additional = ["de-DE", "es-ES", "fr-FR", "ja-JP", "ko-KR", "pt-BR", "pt-PT", "ru-RU", "tr-TR", "zh-CN"]
		self.environment["PLAY_ADDITIONAL_LOCALES"] = ", ".join(reversed(additional))
		languages = ["en-US", "it-IT", *additional]
		self.bump("1.0.1", "".join(f"<{tag}>{tag}: 1 < 2 -> 3 > 2</{tag}>" for tag in reversed(languages)))

		self.assertEqual(self.notes("beta", "1.0.1"), {f"whatsnew-{tag}": f"{tag}: 1 < 2 -> 3 > 2" for tag in languages})

		notes = self.notes("production", "1.0.1", "<zh-CN>3 -> 4</zh-CN>")
		self.assertEqual(list(notes.items()), [(tag, f"{tag}: 1 < 2 -> 3 > 2") for tag in languages[:-1]] + [("zh-CN", "3 -> 4")])

	def test_gate_removes_stale_files_and_filters_overrides(self):
		self.bump("1.0.1", "<en-US>Rain</en-US><it-IT>Pioggia</it-IT><fr-FR>Pluie</fr-FR><de-DE>Regen</de-DE>")
		baseline = {"whatsnew-en-US": "Rain", "whatsnew-it-IT": "Pioggia"}
		self.assertEqual(self.notes("beta", "1.0.1"), baseline)

		self.environment["PLAY_ADDITIONAL_LOCALES"] = "fr-FR"
		self.assertEqual(self.notes("beta", "1.0.1"), {**baseline, "whatsnew-fr-FR": "Pluie"})
		self.assertEqual(self.notes("production", "1.0.1", "<de-DE>Wind</de-DE>"), {"en-US": "Rain", "it-IT": "Pioggia", "fr-FR": "Pluie"})
		self.assertIn("de-DE", self.diagnostics)

		self.environment["PLAY_ADDITIONAL_LOCALES"] = ""
		(self.root / "whatsnew" / "whatsnew-es-US").write_text("Old")
		self.assertEqual(self.notes("beta", "1.0.1"), baseline)

	def test_incomplete_history_drops_only_the_affected_translation(self):
		self.environment["PLAY_ADDITIONAL_LOCALES"] = "pt-BR,pt-PT"
		self.bump("1.0.1", "<en-US>Rain</en-US><pt-BR>Chuva</pt-BR><pt-PT>Chuva</pt-PT>")
		self.bump("1.0.2", "<en-US>Sun</en-US><pt-PT>Sol\nChuva</pt-PT>")
		self.bump("1.0.3", "<en-US>Wind</en-US><pt-BR>Vento</pt-BR><pt-PT>Vento</pt-PT>")
		self.assertEqual(self.notes("production", "1.0.3"), {"en-US": "Wind\nSun\nRain", "pt-PT": "Vento\nSol\nChuva"})

	def test_malformed_bump_blocks_do_not_leak_into_valid_siblings(self):
		self.environment["PLAY_ADDITIONAL_LOCALES"] = "de-DE,fr-FR,ja-JP,es-ES"
		self.bump("1.0.1", "<en-US>Rain</en-US><de-DE>A<fr-FR>B</fr-FR></de-DE><it-IT>A</it-IT><it-IT>B</it-IT><es-ES>" + "𐐀" * 501 + "</es-ES><ja-JP>" + "𐐀" * 500 + "</ja-JP>")
		self.assertEqual(self.notes("beta", "1.0.1"), {"whatsnew-en-US": "Rain", "whatsnew-ja-JP": "𐐀" * 500})

	def test_unmatched_bump_tags_warn_without_losing_valid_notes(self):
		self.bump("1.0.1", "<de-DE>Missing end\n<en-US>Rain</en-US><fr-FR>Broken</it-IT>")
		self.assertEqual(self.notes("beta", "1.0.1"), {"whatsnew-en-US": "Rain"})
		self.assertIn("de-DE", self.diagnostics)
		self.assertIn("fr-FR", self.diagnostics)
		self.assertNotIn("en-US", self.diagnostics)

	def test_duplicate_opener_does_not_swallow_a_sibling_or_its_history(self):
		self.bump("1.0.1", "<en-US>Sun</en-US><it-IT>Sole</it-IT>")
		body = "<it-IT>Broken<en-US>Rain</en-US><it-IT>Pioggia</it-IT>"
		self.bump("1.0.2", body)
		self.assertEqual(self.notes("beta", "1.0.2"), {"whatsnew-en-US": "Rain"})
		self.assertEqual(self.notes("production", "1.0.2"), {"en-US": "Rain\nSun"})
		self.assert_rejected(dict(self.environment, PLAY_RELEASE_NOTES=body))

	def test_nested_locale_cannot_publish_as_english(self):
		for index, tag in enumerate(("zh-Hans", "it_IT", "it"), 1):
			with self.subTest(tag=tag):
				body = f"<en-US>Rain<{tag}>Pioggia</{tag}></en-US>"
				self.commit("fix: rain")
				self.bump(f"1.0.{index}", body)
				self.assertEqual(self.notes("beta", f"1.0.{index}"), {"whatsnew-en-US": "- fix: rain"})
				self.assert_rejected(dict(self.environment, PLAY_RELEASE_NOTES=body))

	def test_invalid_override_or_configuration_stops_promotion(self):
		self.bump("1.0.1", "<en-US>Rain</en-US>")
		for invalid in ("stray", "<es-US>A</es-US>", "<fr-FR> </fr-FR>", "<de-DE>A</fr-FR>", "<de-DE>A", "<it-IT>A</it-IT><it-IT>B</it-IT>", "<en-US>A<it-IT>B</it-IT></en-US>", "<ja-JP>" + "𐐀" * 501 + "</ja-JP>"):
			with self.subTest(invalid=invalid):
				self.assert_rejected(dict(self.environment, PLAY_RELEASE_NOTES="<en-US>Valid</en-US>" + invalid))

		self.assert_rejected(dict(self.environment, PLAY_ADDITIONAL_LOCALES="de-DE,es-419"))
		self.assert_rejected(dict(self.environment, PLAY_ADDITIONAL_LOCALES="de-DE,fr-FR,"))

	def assert_rejected(self, environment):
		result = subprocess.run([sys.executable, SCRIPT, "production", "1.0.0", "1.0.1"], cwd=self.root, env=environment, text=True, capture_output=True)
		self.assertNotEqual(result.returncode, 0)
		self.assertEqual(result.stdout, "")

	def test_beta_reads_only_tagged_commit_blocks_without_trailers(self):
		self.bump("1.0.1", f"<en-US>\n• Sun\n• Rain\n</en-US>\n\n<it-IT>\n• Sole\n• Pioggia\n</it-IT>\n\n{TRAILER}")
		self.bump("1.0.2", "<en-US>Not yet</en-US>")
		self.assertEqual(self.notes("beta", "1.0.1"), {"whatsnew-en-US": "• Sun\n• Rain", "whatsnew-it-IT": "• Sole\n• Pioggia"})

	def test_annotated_tag_uses_commit_body_not_tag_message(self):
		self.commit("chore: bump version to 1.0.1", "<en-US>New grass</en-US>")
		self.git("-c", "tag.gpgSign=false", "tag", "-a", "1.0.1", "-m", "<it-IT>Not release notes</it-IT>")
		self.assertEqual(self.notes("beta", "1.0.1"), {"whatsnew-en-US": "New grass"})

	def test_regeneration_removes_previous_italian_file_for_trailer_only_bump(self):
		self.bump("1.0.1", "<en-US>Clouds</en-US><it-IT>Nuvole</it-IT>")
		self.notes("beta", "1.0.1")
		self.commit("fix: fog")
		self.bump("1.0.2", TRAILER)
		self.assertEqual(self.notes("beta", "1.0.2"), {"whatsnew-en-US": "- fix: fog"})

	def test_override_cannot_mask_unknown_preview_tags(self):
		environment = dict(self.environment, PLAY_RELEASE_NOTES="<en-US>Clouds</en-US><it-IT>Nuvole</it-IT>")
		for previous, target in (("0.9.0", "1.0.0"), ("1.0.0", "1.0.1")):
			with self.subTest(previous=previous, target=target):
				result = subprocess.run([sys.executable, SCRIPT, "production", previous, target], cwd=self.root, env=environment, text=True, capture_output=True)
				self.assertNotEqual(result.returncode, 0)
				self.assertEqual(result.stdout, "")

	def test_beta_empty_or_invalid_notes_use_existing_generator(self):
		for index, body in enumerate(("", TRAILER, "Internal details", "<en-US>  </en-US>", "<en-US>Missing end", "<en-US>Broken</it-IT>", "<en-US>" + "x" * 501 + "</en-US>"), 1):
			with self.subTest(body=body):
				self.commit(f"fix: rain {index}")
				self.bump(f"1.0.{index}", body)
				self.assertEqual(self.notes("beta", f"1.0.{index}"), {"whatsnew-en-US": f"- fix: rain {index}"})

	def test_beta_italian_only_keeps_generated_english(self):
		self.bump("1.0.1", "<it-IT>Pioggia</it-IT>")
		self.assertEqual(self.notes("beta", "1.0.1"), {"whatsnew-en-US": "* Maintenance and improvements", "whatsnew-it-IT": "Pioggia"})

	def test_promotion_respects_both_bounds_and_deduplicates_newest_first(self):
		self.bump("1.0.1", "<en-US>Sun\nRain</en-US>\n<it-IT>Sole\nPioggia</it-IT>")
		self.commit("feat: clouds", "<en-US>Not a release</en-US>")
		self.bump("1.0.2", "<en-US>Clouds\nRain</en-US>\n<it-IT>Nuvole\nPioggia</it-IT>")
		self.bump("1.0.3", TRAILER)
		self.assertEqual(self.notes("production", "1.0.2"), {"en-US": "Clouds\nRain\nSun", "it-IT": "Nuvole\nPioggia\nSole"})

	def test_missing_middle_release_uses_full_english_range_and_no_partial_italian(self):
		self.commit("feat: clouds")
		self.bump("1.0.1", "<en-US>Clouds</en-US>\n<it-IT>Nuvole</it-IT>")
		self.commit("fix: wind")
		self.bump("1.0.2", TRAILER)
		self.bump("1.0.3", "<en-US>Rain</en-US>\n<it-IT>Pioggia</it-IT>")
		self.assertEqual(self.notes("production", "1.0.3"), {"en-US": "- fix: wind\n- feat: clouds"})

	def test_overrides_win_per_language_including_across_legacy_tags(self):
		self.bump("1.0.1", "<en-US>Rain</en-US>\n<it-IT>Pioggia</it-IT>")
		self.assertEqual(self.notes("production", "1.0.1", "<it-IT>Novità</it-IT>"), {"en-US": "Rain", "it-IT": "Novità"})

		self.bump("1.0.2", "")
		self.assertEqual(self.notes("production", "1.0.2", "<en-US>New skies</en-US><it-IT>Nuovi cieli</it-IT>"), {"en-US": "New skies", "it-IT": "Nuovi cieli"})

	def test_aggregation_fits_whole_lines_at_unicode_limit(self):
		self.bump("1.0.1", "<en-US>À\nOlder</en-US>")
		self.bump("1.0.2", "<en-US>" + "è" * 498 + "</en-US>")
		self.assertEqual(self.notes("production", "1.0.2"), {"en-US": "è" * 498 + "\nÀ"})

	def test_generated_notes_omit_an_incomplete_bullet_and_warn(self):
		self.commit("fix: older change")
		self.commit("fix: " + "è" * 491)
		self.bump("1.0.1", TRAILER)
		for mode, key in (("beta", "whatsnew-en-US"), ("production", "en-US")):
			with self.subTest(mode=mode):
				self.assertEqual(self.notes(mode, "1.0.1")[key], "- fix: " + "è" * 491)
				self.assertIn("::warning::", self.diagnostics)

	def test_oversized_first_generated_line_is_shortened_not_dropped(self):
		self.commit("fix: " + "è" * 494)
		self.bump("1.0.1", "")
		self.assertEqual(self.notes("production", "1.0.1")["en-US"], "- fix: " + "è" * 492 + "…")
		self.assertIn("::warning::", self.diagnostics)

	def test_initial_promotion_without_a_production_tag_uses_target_only(self):
		self.bump("1.0.1", "<en-US>New</en-US>")
		self.assertEqual(self.notes("production", "1.0.1", previous=""), {"en-US": "New"})
