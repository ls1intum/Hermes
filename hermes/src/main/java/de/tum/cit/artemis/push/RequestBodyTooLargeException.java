package de.tum.cit.artemis.push;

import java.io.IOException;

/**
 * Thrown while reading a request body that exceeds the configured limit and did not declare its length up front.
 */
public class RequestBodyTooLargeException extends IOException {

    public RequestBodyTooLargeException(long maxBytes) {
        super("Request body exceeds the limit of " + maxBytes + " bytes");
    }
}
