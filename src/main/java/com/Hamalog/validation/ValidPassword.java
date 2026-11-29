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
 * 비밀번호 규칙 (회원가입·비밀번호 변경 공통)
 *
 * <p>8~20자, 영문·숫자·특수문자를 각각 1자 이상 포함한다. 특수문자는 공백을 뺀 ASCII 기호
 * ({@code !"#$%&'()*+,-./:;<=>?@[\]^_`{|}~}) 전부를 허용한다. 한글·공백은 허용하지 않는다.
 *
 * <p>null 은 통과시킨다. 필수 여부는 {@code @NotBlank} 로 따로 건다.
 * 규칙을 바꿀 때는 이 파일과 API 명세(docs/shared/API-specification.md)의 비밀번호 규칙을 함께 고친다.
 */
@Documented
@Constraint(validatedBy = {})
@Target({FIELD, METHOD, PARAMETER, ANNOTATION_TYPE})
@Retention(RUNTIME)
@Pattern(regexp = ValidPassword.REGEX)
@ReportAsSingleViolation
public @interface ValidPassword {

    /** 영문 1자 이상 + 숫자 1자 이상 + 기호 1자 이상, 전체는 공백 없는 ASCII 8~20자 */
    String REGEX = "^(?=.*[A-Za-z])(?=.*\\d)(?=.*[!-/:-@\\[-`{-~])[!-~]{8,20}$";

    String message() default "{member.password.rule}";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};
}
