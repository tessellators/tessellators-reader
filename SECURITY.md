# Security policy

## Report a vulnerability

Please do not open a public issue for a security problem. Open the [Security tab](https://github.com/tessellators/tessellators-reader/security) of this repository and choose **Report a vulnerability**. The report stays private. Include:

- what you found and where (file, function, version or commit),
- how to reproduce it, if possible with a file that contains no personal data,
- what an attacker could do with it.

This is a volunteer project. There is no guaranteed response time.

## Supported versions

Only the latest release gets fixes.

## Check a download

Every release lists the SHA-256 checksum of its APK in `SHA256SUMS.txt`. Compare it with the output of:

- Windows: `certutil -hashfile tessellators-reader-<version>.apk SHA256`
- macOS: `shasum -a 256 tessellators-reader-<version>.apk`
- Linux: `sha256sum tessellators-reader-<version>.apk`

Every APK is signed with the same key. Show its certificate with `apksigner verify --print-certs tessellators-reader-<version>.apk`, which is part of the Android SDK build tools. The SHA-256 digest must be:

```text
aaf494200bfcee6abc3eea6e95cbeeeba3b51e8d4f3f9680f2682b93839ad225
```

Android itself refuses an update that is signed with another key.
