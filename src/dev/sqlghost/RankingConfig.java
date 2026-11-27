package dev.sqlghost;

import java.time.Duration;

final class RankingConfig {
   static final int MAX_CANDIDATES = 64, MAX_CONTEXT_LENGTH = 8;
   static final double BAYES_ALPHA = 5, BACKOFF_K = 10;
   static final double SELECT_PRIOR = 8, DEFAULT_PRIOR = 1;
   static final int SESSION_HALF_LIFE_HOURS = 2, SHORT_HALF_LIFE_DAYS = 7, LONG_HALF_LIFE_DAYS = 90;
   static final long SESSION_HALF_LIFE = Duration.ofHours(SESSION_HALF_LIFE_HOURS).toMillis();
   static final long SHORT_HALF_LIFE = Duration.ofDays(SHORT_HALF_LIFE_DAYS).toMillis();
   static final long LONG_HALF_LIFE = Duration.ofDays(LONG_HALF_LIFE_DAYS).toMillis();
   static final long[] HALF_LIVES = {SESSION_HALF_LIFE, SHORT_HALF_LIFE, LONG_HALF_LIFE};
   static final double SESSION_WEIGHT = .50, SHORT_WEIGHT = .30, LONG_WEIGHT = .20;
   static final double[] HISTORY_WEIGHTS = {SESSION_WEIGHT, SHORT_WEIGHT, LONG_WEIGHT};
   static final double MARKOV_WEIGHT = .70, GRAPH_WEIGHT = .20, LEXICAL_WEIGHT = .10;
   static final double[] SOURCE_WEIGHTS = {MARKOV_WEIGHT, GRAPH_WEIGHT, LEXICAL_WEIGHT};
   static final int MAX_STATEMENT_TOKENS = 4096, MAX_HISTORY_STATEMENTS = 10000, MAX_HISTORY_PER_CONNECTION = 5000;
   static final int MAX_SUGGESTION_TOKENS = 12, MAX_SUGGESTION_CHARS = 120;
   static final double MIN_FIRST_PROBABILITY = .65, MIN_NEXT_PROBABILITY = .80;
   static final double MIN_MARGIN = .15, MAX_NORMALIZED_ENTROPY = .65, MIN_SEQUENCE_PROBABILITY = .50;
   static final double STABILITY_MARGIN = .10;
   static final int TIME_BUDGET_MS = 20, MAX_GRAPH_DEPTH = 2;
   static final int MIN_CONTEXT_OBSERVATIONS = 3;
   static final double CASE_INSENSITIVE_MATCH = .95;
   static final double FOREIGN_KEY_WEIGHT = 1, OWNERSHIP_WEIGHT = 1, OBSERVED_JOIN_WEIGHT = .80;
   static final double DEPENDENCY_WEIGHT = .60, COOCCURRENCE_WEIGHT = .40, GRAPH_DISTANCE_DECAY = .75;
   static final double EXECUTED = 1, MANUAL = .70, ACCEPTED = .50, PARTIAL = .25;
   private RankingConfig() {}
}
