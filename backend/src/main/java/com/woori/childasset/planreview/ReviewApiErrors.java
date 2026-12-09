package com.woori.childasset.planreview;
import com.woori.childasset.global.error.BusinessException;
import com.woori.childasset.global.web.TraceIdFilter;
import com.woori.childasset.householdfinance.analysis.FinanceAnalysisService.AnalysisFailure;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.dao.DataAccessException;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import java.util.Map;

/** Keep domain failures in the BE4 API instead of forwarding to the protected /error route. */
@RestControllerAdvice(assignableTypes = {ReviewController.class, LocalFollowUpDemoController.class,
        IncreaseRecommendationController.class, ReviewChatController.class})
public class ReviewApiErrors {
    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<?> status(ResponseStatusException e,HttpServletRequest request){
        return error(e.getStatusCode().value(),"REVIEW_"+e.getStatusCode().value(),e.getReason()==null?"검토 상태와 권한을 확인해 주세요.":e.getReason(),request);
    }
    @ExceptionHandler(BusinessException.class)
    ResponseEntity<?> business(BusinessException e,HttpServletRequest request){return error(e.code().status().value(),e.code().name(),e.code().defaultMessage(),request);}
    @ExceptionHandler(AnalysisFailure.class)
    ResponseEntity<?> scope(AnalysisFailure e,HttpServletRequest request){return error(e.code().name().equals("UPSTREAM_UNAVAILABLE")?503:403,e.code().name(),"분석 범위와 현재 동의·공유 권한을 확인해 주세요.",request);}
    @ExceptionHandler({HttpMessageNotReadableException.class,MissingRequestHeaderException.class,MethodArgumentTypeMismatchException.class,IllegalArgumentException.class})
    ResponseEntity<?> invalid(Exception e,HttpServletRequest request){return error(400,"INVALID_INPUT","식별자와 입력값을 확인해 주세요.",request);}
    @ExceptionHandler(DataAccessException.class)
    ResponseEntity<?> database(DataAccessException e,HttpServletRequest request){return error(503,"UPSTREAM_UNAVAILABLE","저장소에 연결하지 못했어요. 다시 확인해 주세요.",request);}
    @ExceptionHandler(Exception.class)
    ResponseEntity<?> unexpected(Exception e,HttpServletRequest request){
        org.slf4j.LoggerFactory.getLogger(ReviewApiErrors.class).warn("BE4 request failed: {} trace={}",e.getClass().getSimpleName(),TraceIdFilter.current(request));
        return error(500,"INTERNAL_ERROR","요청을 완료하지 못했어요. 계획 상태를 다시 조회해 주세요.",request);
    }
    private ResponseEntity<?> error(int status,String code,String message,HttpServletRequest request){
        return ResponseEntity.status(status).body(Map.of("code",code,"message",message,"traceId",TraceIdFilter.current(request)==null?java.util.UUID.randomUUID().toString():TraceIdFilter.current(request)));
    }
}
