package com.mealmind.security;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a controller parameter of type Long that receives the id of the logged-in user, taken from the verified token.
 * Resolved by {@link CurrentUserIdArgumentResolver}; there is no default, a request without a login gets a 401.
 */
@Documented
@Target(ElementType.PARAMETER)
@Retention(RetentionPolicy.RUNTIME)
public @interface CurrentUserId {
}
