package com.netscope.traffic;

/** Known counter integer width. Wrap handling is only applied when the width is known. */
public enum CounterWidth {
    BITS_32,
    BITS_64,
    UNKNOWN
}
