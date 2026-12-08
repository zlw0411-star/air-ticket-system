package com.airline.ticket.config;

import com.airline.ticket.common.ErrorCodeEnum;
import com.airline.ticket.user.SysUser;
import com.airline.ticket.user.UserVO;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class XssAndVoTest {
    @Test
    void sanitizesScriptTagsAndHtmlTags() {
        assertEquals("hello", XssFilter.sanitize("<script>alert(1)</script>hello"));
        assertEquals("Bob", XssFilter.sanitize("<b>Bob</b>"));
        assertEquals("click", XssFilter.sanitize("javascript:click"));
        assertNull(XssFilter.sanitize(null));
    }

    @Test
    void userVoMapsFieldsWithoutPasswordHash() {
        SysUser user = new SysUser();
        user.setId(9L);
        user.setUsername("alice");
        user.setPasswordHash("secret-hash");
        user.setRealName("Alice");
        user.setRole("PASSENGER");
        user.setEnabled(true);

        UserVO vo = UserVO.from(user);
        assertEquals(9L, vo.id());
        assertEquals("alice", vo.username());
        assertEquals("PASSENGER", vo.role());
        assertNull(UserVO.from(null));
        assertEquals(429, ErrorCodeEnum.TOO_MANY_REQUESTS.getCode());
    }
}
