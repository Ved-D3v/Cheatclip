package com.cheatclip.clip;

/** One already-JPEG-compressed video frame held in the ring buffer. */
public record Frame(long tsNs, byte[] jpeg, int w, int h) {}
