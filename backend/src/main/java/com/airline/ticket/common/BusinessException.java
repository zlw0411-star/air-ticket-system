package com.airline.ticket.common;

public class BusinessException extends RuntimeException {
    private final int code;

    public BusinessException(String message) {
        this(ErrorCodeEnum.BAD_REQUEST.getCode(), message);
    }

    public BusinessException(ErrorCodeEnum errorCode) {
        this(errorCode.getCode(), errorCode.getDefaultMessage());
    }

    public BusinessException(ErrorCodeEnum errorCode, String message) {
        this(errorCode.getCode(), message);
    }

    public BusinessException(int code, String message) {
        super(message);
        this.code = code;
    }

    public int getCode() {
        return code;
    }
}
