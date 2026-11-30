package com.Hamalog.security.annotation;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface RequireResourceOwnership {
    
    /**
     * 소유권을 확인할 리소스 종류. 회원 ID 자체를 받는 종류는 두지 않는다 — 누구의 데이터인지는
     * {@link CurrentMemberId} 가 정한다 (경로에 회원 ID 를 받던 MEMBER·*_BY_MEMBER 는 옛 경로와 함께 없앴다).
     */
    enum ResourceType {
        MEDICATION_RECORD("medication-record"),
        MEDICATION_SCHEDULE("medication-schedule"),
        MOOD_DIARY("mood-diary");

        private final String value;
        
        ResourceType(String value) {
            this.value = value;
        }
        
        public String getValue() {
            return value;
        }
    }
    
    /**
     * Ownership validation strategy
     */
    enum OwnershipStrategy {
        DIRECT,           // Direct resource ownership validation
        THROUGH_SCHEDULE, // Validate through medication schedule
        THROUGH_MEMBER    // Validate through member
    }
    
    /**
     * Parameter extraction strategy
     */
    enum ParameterSource {
        PATH_VARIABLE,    // Extract from @PathVariable
        REQUEST_PARAM,    // Extract from @RequestParam
        REQUEST_BODY      // Extract from request body field
    }
    
    /**
     * Resource type to validate ownership for
     */
    ResourceType resourceType();
    
    /**
     * Parameter name to extract resource ID from
     */
    String paramName();
    
    /**
     * Ownership validation strategy (default: DIRECT)
     */
    OwnershipStrategy strategy() default OwnershipStrategy.DIRECT;
    
    /**
     * Parameter extraction source (default: PATH_VARIABLE)
     */
    ParameterSource source() default ParameterSource.PATH_VARIABLE;
    
    /**
     * Field name in request body to extract ID from (when source = REQUEST_BODY)
     */
    String bodyField() default "";
    
    /**
     * HTTP status code to return on authorization failure
     */
    int errorStatus() default 403;
    
    /**
     * Error message for authorization failure
     */
    String errorMessage() default "접근 권한이 없습니다.";
}