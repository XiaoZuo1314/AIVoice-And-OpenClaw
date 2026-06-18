package com.cloudzao.aivoice.user.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.cloudzao.aivoice.user.entity.AivoiceUser;
import com.cloudzao.aivoice.user.mapper.AivoiceUserMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

/**
 * 小程序微信用户查建。
 */
@Service
@RequiredArgsConstructor
public class AivoiceUserService {

    private final AivoiceUserMapper userMapper;

    @Transactional
    public AivoiceUser findOrCreateByOpenId(String openid, String unionid) {
        if (!StringUtils.hasText(openid)) {
            throw new IllegalArgumentException("openid must not be blank");
        }
        AivoiceUser existing = userMapper.selectOne(
                new LambdaQueryWrapper<AivoiceUser>()
                        .eq(AivoiceUser::getWechatOpenid, openid.trim()));
        if (existing != null) {
            if (StringUtils.hasText(unionid) && !unionid.equals(existing.getWechatUnionid())) {
                existing.setWechatUnionid(unionid);
                userMapper.updateById(existing);
            }
            return existing;
        }
        AivoiceUser created = AivoiceUser.forWeChatUser(openid.trim(), unionid);
        userMapper.insert(created);
        return created;
    }
}
