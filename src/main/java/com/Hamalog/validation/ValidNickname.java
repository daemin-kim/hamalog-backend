package com.Hamalog.validation;

import static java.lang.annotation.ElementType.ANNOTATION_TYPE;
import static java.lang.annotation.ElementType.FIELD;
import static java.lang.annotation.ElementType.METHOD;
import static java.lang.annotation.ElementType.PARAMETER;
import static java.lang.annotation.RetentionPolicy.RUNTIME;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;
import jakarta.validation.ReportAsSingleViolation;
import jakarta.validation.constraints.Pattern;
import java.lang.annotation.Documented;
import java.lang.annotation.Retention;
import java.lang.annotation.Target;

/**
 * 닉네임 규칙 (회원가입·프로필 수정·회원 엔티티 공통)
 *
 * <p>한글 완성형·영문·숫자 1~10자. 공백·특수문자는 허용하지 않는다. null 은 통과시킨다.
 */
@Documented
@Constraint(validatedBy = {})
@Target({FIELD, METHOD, PARAMETER, ANNOTATION_TYPE})
@Retention(RUNTIME)
@Pattern(regexp = ValidNickname.REGEX)
@ReportAsSingleViolation
public @interface ValidNickname {

    String REGEX = "^[가-힣a-zA-Z0-9]{1,10}$";

    String message() default "{member.nickname.pattern}";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};
}
