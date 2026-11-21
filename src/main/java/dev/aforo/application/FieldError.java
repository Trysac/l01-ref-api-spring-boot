package dev.aforo.application;

/**
 * A field error of a {@code validation-failed} problem with its message in both supported
 * languages (RN-14); the web layer picks one.
 *
 * @param field JSON Pointer of the field or parameter name
 * @param en    English message
 * @param es    Spanish message
 */
public record FieldError(String field, String en, String es) {
}
