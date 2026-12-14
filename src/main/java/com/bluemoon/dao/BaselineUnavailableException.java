package com.bluemoon.dao;

import java.sql.SQLException;

public final class BaselineUnavailableException extends SQLException {
    public BaselineUnavailableException(){super("baseline: thiếu bằng chứng/prior-status hợp lệ hoặc lịch sử trước mốc chưa xác minh");}
}
