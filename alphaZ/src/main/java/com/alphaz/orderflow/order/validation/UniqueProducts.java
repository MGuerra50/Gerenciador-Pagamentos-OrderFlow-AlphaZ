package com.alphaz.orderflow.order.validation;

import java.lang.annotation.Retention;
import java.lang.annotation.Target;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;

import static java.lang.annotation.ElementType.FIELD;
import static java.lang.annotation.ElementType.METHOD;
import static java.lang.annotation.ElementType.PARAMETER;
import static java.lang.annotation.RetentionPolicy.RUNTIME;

@Target({FIELD, METHOD, PARAMETER})
@Retention(RUNTIME)
@Constraint(validatedBy = UniqueProductsValidator.class)
public @interface UniqueProducts {

    String message() default "Um produto não pode aparecer mais de uma vez na compra.";
    Class<?>[] groups() default {};
    Class<? extends Payload>[] payload() default {};
}
