"""Download bounded artwork from GitHub attachments and their HTTPS storage redirects."""

from __future__ import annotations

from urllib.parse import urlsplit
from urllib.request import HTTPRedirectHandler, Request, build_opener


MAX_ASSET_BYTES = 12 * 1024 * 1024


def trusted_asset_host(hostname: str | None, path: str, query: str) -> bool:
	if hostname == "github.com":
		return path.startswith("/user-attachments/assets/") and not query

	return hostname == "github-production-user-asset-6210df.s3.amazonaws.com"


def validate_asset_url(url: str) -> None:
	parts = urlsplit(url)
	if parts.scheme != "https":
		raise ValueError("Artwork URLs must use HTTPS")

	if parts.username or parts.password or parts.port or parts.fragment:
		raise ValueError("Artwork URLs may not contain credentials, ports or fragments")

	if not trusted_asset_host(parts.hostname, parts.path, parts.query):
		raise ValueError("Unexpected artwork download URL")


class SecureAssetRedirectHandler(HTTPRedirectHandler):
	def redirect_request(self, req, fp, code, msg, headers, newurl):
		validate_asset_url(newurl)

		return super().redirect_request(req, fp, code, msg, headers, newurl)


def download_asset(url: str) -> bytes:
	validate_asset_url(url)
	opener = build_opener(SecureAssetRedirectHandler())
	with opener.open(Request(url, headers={"User-Agent": "Weatherd-Asset-Preparation"}), timeout=30) as response:
		validate_asset_url(response.geturl())
		data = response.read(MAX_ASSET_BYTES + 1)

	if len(data) > MAX_ASSET_BYTES:
		raise ValueError("Unexpectedly large input asset")

	return data
