package com.localai.baritoneai.core;

/** Una salida posible ante una situacion, con lo que se sabe de ella. Mayor score = mejor. */
public record Option(Order order, String note, double score) {}
