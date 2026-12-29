package com.sniperoftdm.emberfrost.storage.efhdr

/**
 * Typed exceptions thrown when encoding or decoding malformed or corrupted .efhdr containers.
 */
sealed class EfhdrException(message: String, cause: Throwable? = null) : RuntimeException(message, cause) {
    class InvalidMagic(message: String) : EfhdrException(message)
    class UnsupportedVersion(val version: Int) : EfhdrException("Unsupported EFHDR version: $version")
    class UnsupportedCodec(val codecId: Int) : EfhdrException("Unsupported EFHDR codec ID: $codecId")
    class InvalidDimensions(message: String) : EfhdrException(message)
    class IntegrityMismatch(message: String) : EfhdrException(message)
    class TruncatedStream(message: String) : EfhdrException(message)
}
