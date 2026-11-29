package com.Hamalog.validation;

import jakarta.validation.Constraint;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.Payload;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 보이는 글자(grapheme) 수 한도 - 사용자 입력 텍스트의 길이 검증 (QA-015). {@code @Size} 는 UTF-16 단위라 이모지를 2 로 센다.
 * null 은 통과 (필수 여부는 {@code @NotBlank} 등으로). 자세한 규칙은 {@link TextLength}.
 */
@Documented
@Constraint(validatedBy = MaxGraphemes.Validator.class)
@Target({ElementType.FIELD, ElementType.METHOD, ElementType.PARAMETER, ElementType.ANNOTATION_TYPE, ElementType.TYPE_USE})
@Retention(RetentionPolicy.RUNTIME)
public @interface MaxGraphemes {

    /** 최대 글자 수 */
    int value();

    String message() default "{validation.maxGraphemes}";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};

    class Validator implements ConstraintValidator<MaxGraphemes, CharSequence> {

        private int max;

        @Override
        public void initialize(MaxGraphemes annotation) {
            this.max = annotation.value();
        }

        @Override
        public boolean isValid(CharSequence value, ConstraintValidatorContext context) {
            return TextLength.fits(value, max);
        }
    }
}
