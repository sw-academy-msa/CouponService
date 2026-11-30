package com.msa.coupon.domain.campaign.exception;

import com.msa.coupon.global.error.ErrorCode;

import org.springframework.http.HttpStatus;

/** 캠페인 업무 오류입니다. 사용자에게 보여도 되는 고정 문장만 담고 입력값은 넣지 않습니다. */
public enum CampaignErrorCode implements ErrorCode {
    CAMPAIGN_CODE_IN_USE(HttpStatus.CONFLICT, "CAMPAIGN_CODE_IN_USE", "같은 코드의 캠페인이 있습니다."),
    CAMPAIGN_ARCHIVED(HttpStatus.CONFLICT, "CAMPAIGN_ARCHIVED", "보관된 캠페인은 활성화할 수 없습니다."),
    CAMPAIGN_DEFINITION_RETIRED(HttpStatus.CONFLICT, "CAMPAIGN_DEFINITION_RETIRED", "종료된 쿠폰 정의의 캠페인은 활성화할 수 없습니다."),
    CAMPAIGN_NOT_FOUND(HttpStatus.NOT_FOUND, "CAMPAIGN_NOT_FOUND", "캠페인을 찾을 수 없습니다."),
    CAMPAIGN_NOT_ACTIVE(HttpStatus.CONFLICT, "CAMPAIGN_NOT_ACTIVE", "진행 중인 캠페인이 아닙니다."),
    CAMPAIGN_SOLD_OUT(HttpStatus.CONFLICT, "CAMPAIGN_SOLD_OUT", "쿠폰이 모두 소진되었습니다."),
    CAMPAIGN_BUDGET_DECREASE(HttpStatus.CONFLICT, "CAMPAIGN_BUDGET_DECREASE", "예산은 늘리기만 가능합니다.");

    private final HttpStatus status;
    private final String code;
    private final String message;

    CampaignErrorCode(HttpStatus status, String code, String message) {
        this.status = status;
        this.code = code;
        this.message = message;
    }

    @Override
    public HttpStatus status() {
        return status;
    }

    @Override
    public String code() {
        return code;
    }

    @Override
    public String message() {
        return message;
    }
}
