package com.huseyin.taskhub.common;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;
import jakarta.validation.ReportAsSingleViolation;
import jakarta.validation.constraints.Pattern;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** For free text. PostgreSQL can't store {@code U+0000}, so without this check it would surface as a 500. */
@Pattern(regexp = "[^\\x00]*")
@ReportAsSingleViolation
@Target({ElementType.FIELD, ElementType.PARAMETER})
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = {})
public @interface NoNullCharacters {

    String message() default "must not contain null characters";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};
}
