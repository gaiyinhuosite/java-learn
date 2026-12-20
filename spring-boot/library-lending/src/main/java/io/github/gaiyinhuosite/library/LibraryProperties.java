package io.github.gaiyinhuosite.library;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "library")
public record LibraryProperties(int loanDays, int fineCentsPerDay, int defaultMaxLoans) {}
