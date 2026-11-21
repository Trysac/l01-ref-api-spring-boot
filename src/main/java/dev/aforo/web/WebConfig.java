package dev.aforo.web;

import dev.aforo.application.Authenticator;
import dev.aforo.application.port.RateLimiter;
import dev.aforo.infrastructure.config.AforoRuntime;
import dev.aforo.infrastructure.contract.ContractDocument;
import dev.aforo.web.filter.AuthFilter;
import dev.aforo.web.filter.CorrelationFilter;
import dev.aforo.web.filter.RoutingFilter;
import dev.aforo.web.support.ProblemWriter;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;

/**
 * Filter chain in precedence order (spec §3.1): correlation, then route table (404/405) and
 * body limit (413), then authentication (401) and rate limits (429). Membership (404), role
 * (403), parameters (400), body (422), preconditions (428/412) and rules (409) are evaluated by
 * the use cases in that order.
 */
@Configuration
public class WebConfig {

    @Bean
    FilterRegistrationBean<CorrelationFilter> correlationFilter() {
        FilterRegistrationBean<CorrelationFilter> bean = new FilterRegistrationBean<>(new CorrelationFilter());
        bean.setOrder(Ordered.HIGHEST_PRECEDENCE);
        return bean;
    }

    @Bean
    FilterRegistrationBean<RoutingFilter> routingFilter(ContractDocument contract, AforoRuntime runtime,
                                                        ProblemWriter problems) {
        FilterRegistrationBean<RoutingFilter> bean =
                new FilterRegistrationBean<>(new RoutingFilter(contract, runtime, problems));
        bean.setOrder(Ordered.HIGHEST_PRECEDENCE + 10);
        return bean;
    }

    @Bean
    FilterRegistrationBean<AuthFilter> authFilter(Authenticator authenticator, RateLimiter limiter,
                                                  AforoRuntime runtime, ProblemWriter problems) {
        FilterRegistrationBean<AuthFilter> bean =
                new FilterRegistrationBean<>(new AuthFilter(authenticator, limiter, runtime, problems));
        bean.setOrder(Ordered.HIGHEST_PRECEDENCE + 20);
        return bean;
    }
}
