package com.tubedrive.data

/**
 * Error taxonomy used by the upload pipeline. Anything that is a plain [java.io.IOException]
 * is treated as transient (network, 5xx) and retried with backoff.
 */

/** The user must do something (sign in again, enable the API, create a channel). Uploads stop. */
class AccountActionRequiredException(message: String) : Exception(message)

/** Daily API quota or channel upload limit reached. Uploads pause until the reset time. */
class QuotaExceededException(val reason: String) : Exception("YouTube limit reached ($reason)")

/** This particular video can't be uploaded (rejected by YouTube). Mark it failed and move on. */
class PermanentUploadException(message: String) : Exception(message)

/** The video file is gone from the device. */
class FileGoneException(message: String) : Exception(message)

/** Sign-in flow problems shown directly to the user. */
class AuthFlowException(message: String) : Exception(message)
