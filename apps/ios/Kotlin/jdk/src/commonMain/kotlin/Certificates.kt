// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
@file:Suppress("PackageDirectoryMismatch")

package java.security.cert

open class CertificateException(message: String? = null) : Exception(message)

class CertificateExpiredException : CertificateException()

class CertificateNotYetValidException : CertificateException()

class CertPathBuilderException : Exception()

/** iOS says it with one of the others. */
class CertPathValidatorException : Exception() {
    enum class BasicReason { EXPIRED, NOT_YET_VALID }

    val reason: BasicReason? get() = null
}
