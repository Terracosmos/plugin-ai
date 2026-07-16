/*
 * Licensed under MIT (https://github.com/ligoj/ligoj/blob/master/LICENSE)
 */
package org.ligoj.app.plugin.ai;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Minimal AWS Signature Version 4 signer (pure JDK — no AWS SDK), enough to call the Bedrock
 * runtime {@code InvokeModel} endpoint. Keeping it dependency-free preserves the single-jar plugin
 * model. Validated against the AWS SigV4 test suite ({@code get-vanilla}).
 */
final class AwsV4Signer {

	private static final DateTimeFormatter AMZ_DATE_TIME = DateTimeFormatter
			.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC);
	private static final DateTimeFormatter AMZ_DATE = DateTimeFormatter.ofPattern("yyyyMMdd")
			.withZone(ZoneOffset.UTC);

	private AwsV4Signer() {
		// utility
	}

	/**
	 * AWS credentials (session token optional, for temporary/SSO credentials).
	 */
	record Credentials(String accessKey, String secretKey, String sessionToken) {
	}

	/**
	 * Compute the SigV4 headers to add to a request.
	 *
	 * @param method  HTTP method (e.g. POST).
	 * @param uri     full request URI (path already URL-encoded).
	 * @param service AWS service name (e.g. {@code bedrock}).
	 * @param region  AWS region (e.g. {@code eu-central-1}).
	 * @param payload request body bytes (empty array for none).
	 * @param creds   AWS credentials.
	 * @param now     signing instant.
	 * @return the headers to add ({@code Authorization}, {@code X-Amz-Date}, and
	 *         {@code X-Amz-Security-Token} when a session token is present).
	 */
	static Map<String, String> sign(final String method, final URI uri, final String service,
			final String region, final byte[] payload, final Credentials creds, final Instant now) {
		final var amzDateTime = AMZ_DATE_TIME.format(now);
		final var amzDate = AMZ_DATE.format(now);
		final var host = uri.getHost();
		final var canonicalUri = (uri.getRawPath() == null || uri.getRawPath().isEmpty()) ? "/" : uri.getRawPath();
		final var canonicalQuery = uri.getRawQuery() == null ? "" : uri.getRawQuery();
		final var payloadHash = hex(sha256(payload));

		// Signed headers (sorted, lowercase). Extra request headers may be sent unsigned.
		final var signed = new TreeMap<String, String>();
		signed.put("host", host);
		signed.put("x-amz-date", amzDateTime);
		if (creds.sessionToken() != null && !creds.sessionToken().isBlank()) {
			signed.put("x-amz-security-token", creds.sessionToken());
		}
		final var canonicalHeaders = new StringBuilder();
		signed.forEach((k, v) -> canonicalHeaders.append(k).append(':').append(v.trim()).append('\n'));
		final var signedHeaderNames = String.join(";", signed.keySet());

		final var canonicalRequest = method + "\n" + canonicalUri + "\n" + canonicalQuery + "\n"
				+ canonicalHeaders + "\n" + signedHeaderNames + "\n" + payloadHash;

		final var scope = amzDate + "/" + region + "/" + service + "/aws4_request";
		final var stringToSign = "AWS4-HMAC-SHA256\n" + amzDateTime + "\n" + scope + "\n"
				+ hex(sha256(canonicalRequest.getBytes(StandardCharsets.UTF_8)));

		final var kDate = hmac(("AWS4" + creds.secretKey()).getBytes(StandardCharsets.UTF_8), amzDate);
		final var kRegion = hmac(kDate, region);
		final var kService = hmac(kRegion, service);
		final var kSigning = hmac(kService, "aws4_request");
		final var signature = hex(hmac(kSigning, stringToSign));

		final var authorization = "AWS4-HMAC-SHA256 Credential=" + creds.accessKey() + "/" + scope
				+ ", SignedHeaders=" + signedHeaderNames + ", Signature=" + signature;

		final Map<String, String> headers = new LinkedHashMap<>();
		headers.put("Authorization", authorization);
		headers.put("X-Amz-Date", amzDateTime);
		if (signed.containsKey("x-amz-security-token")) {
			headers.put("X-Amz-Security-Token", creds.sessionToken());
		}
		return headers;
	}

	private static byte[] hmac(final byte[] key, final String data) {
		try {
			final var mac = Mac.getInstance("HmacSHA256");
			mac.init(new SecretKeySpec(key, "HmacSHA256"));
			return mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
		} catch (final Exception e) {
			throw new IllegalStateException("HMAC-SHA256 failed", e);
		}
	}

	private static byte[] sha256(final byte[] data) {
		try {
			return MessageDigest.getInstance("SHA-256").digest(data);
		} catch (final Exception e) {
			throw new IllegalStateException("SHA-256 failed", e);
		}
	}

	private static String hex(final byte[] bytes) {
		final var sb = new StringBuilder(bytes.length * 2);
		for (final byte b : bytes) {
			sb.append(Character.forDigit((b >> 4) & 0xF, 16)).append(Character.forDigit(b & 0xF, 16));
		}
		return sb.toString();
	}
}
