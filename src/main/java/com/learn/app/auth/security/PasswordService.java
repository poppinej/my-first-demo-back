package com.learn.app.auth.security;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.crypto.password.Pbkdf2PasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * 慢哈希口径：PBKDF2 加盐，只存哈希；首尾空格参与校验，不做 trim。
 *
 * <p>不用 BCrypt：它按 UTF-8 <b>字节</b>截断输入（72 字节上限），而契约规定口令长度按 8–64 <b>字符</b> 计，含中文等字符的合法口令会超限并抛异常，把注册变成
 * 500。
 */
@Component
public class PasswordService {

    /** 账号不存在时用它做一次等价校验，让响应时间不泄露账号是否存在。 */
    private static final String DUMMY_PLAIN = "dummy-password-for-timing-equalization";

    private final PasswordEncoder encoder = Pbkdf2PasswordEncoder.defaultsForSpringSecurity_v5_8();
    private final String dummyHash = encoder.encode(DUMMY_PLAIN);

    public String hash(String rawPassword) {
        return encoder.encode(rawPassword);
    }

    public boolean matches(String rawPassword, String storedHash) {
        return encoder.matches(rawPassword, storedHash);
    }

    /** 恒定执行一次慢哈希比较，结果恒为 false；供「账号不存在」分支调用。 */
    public boolean verifyDummy(String rawPassword) {
        return encoder.matches(rawPassword == null ? "" : rawPassword, dummyHash);
    }
}
