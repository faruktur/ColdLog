package com.fleetstream.rules;

import java.time.Instant;

/**
 * Kural değerlendirme state'i (B-02): kural başına streak + fired bayrağı.
 * Asset son-durum state'i ayrı bir şeydir (H-06, hld.md 5.1) ve bu modülün işi değil.
 *
 * <p>İki streak var çünkü FR-15 ters streak'tir: ihlal süresi Alert açar, eşik içi süre
 * onu kapatır (H-02 - resolve yalnızca pozitif gözlemle).
 *
 * <p>Streak {@code event_time} ekseninde ölçülür: aynı okumanın iki kez işlenmesi streak'i
 * yanlış ilerletmez (hld.md 2.3'ün H-13 notu).
 */
public record RuleState(Instant violationStreakStart, Instant okStreakStart, boolean fired) {

    public static final RuleState IDLE = new RuleState(null, null, false);
}
