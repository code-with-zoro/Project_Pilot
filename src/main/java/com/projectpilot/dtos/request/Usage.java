package com.projectpilot.dtos.request;

import com.projectpilot.enums.Provider;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;

public final class Usage {
    public record Limits(@Min(1) long dailyTokens,@Min(1) long monthlyTokens,
        @Positive BigDecimal dailyUsd,@Positive BigDecimal monthlyUsd,
        @Min(1) int maxTokens,@Min(1) @Max(1000) int concurrent,@Min(1) int requestsPerMinute,
        @Min(1) int dailyEmbeddings) {
        public static Limits defaults() { return new Limits(5_000_000,50_000_000,null,null,131072,4,120,2000); }
    }
    public record Price(@NotNull Provider provider,@NotBlank @Size(max=160) String model,
        @NotNull @PositiveOrZero @Digits(integer=10,fraction=8) BigDecimal inputRate,
        @NotNull @PositiveOrZero @Digits(integer=10,fraction=8) BigDecimal outputRate,
        @Min(512) @Max(2000000) int contextTokens) {}
    public record Summary(Limits limits,long requestsToday,long chargedToday,long chargedMonth,
        long remainingToday,long remainingMonth,long active,long lastMinute,long embeddingsToday,
        BigDecimal chargedUsdToday,BigDecimal chargedUsdMonth,BigDecimal remainingUsdToday,
        BigDecimal remainingUsdMonth,BigDecimal estimatedMonth,long unknownCostMonth,long unknownTokensMonth) {}
}
