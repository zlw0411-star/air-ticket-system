package com.airline.ticket.ratelimit;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface RateLimit {
    String scene();

    KeyType keyType() default KeyType.IP;

    long windowSeconds() default 60;

    int maxRequests() default 10;

    enum KeyType {
        IP,
        USER
    }
}
