package com.cloudzao.aivoice.user.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;
import java.util.UUID;

@TableName("aivoice_user")
@Getter
@Setter
@NoArgsConstructor
public class AivoiceUser {

    @TableId(type = IdType.INPUT)
    private UUID id;

    private String displayName;

    private LocalDateTime createdAt;

    public AivoiceUser(String displayName) {
        this.id = UUID.randomUUID();
        this.displayName = displayName;
        this.createdAt = LocalDateTime.now();
    }
}
