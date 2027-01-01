package com.psthetech.swara.korokae.v2;

/** A separation step failed for a reason the user can be told about. */
final class KorokaeException extends Exception {

    final KorokaeFailure failure;

    KorokaeException(KorokaeFailure failure, String detail) {
        this(failure, detail, null);
    }

    KorokaeException(KorokaeFailure failure, String detail, Throwable cause) {
        super(detail, cause);
        this.failure = failure;
    }
}
