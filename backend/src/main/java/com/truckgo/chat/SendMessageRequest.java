package com.truckgo.chat;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record SendMessageRequest(
        @NotBlank(message = "Vui lòng nhập tin nhắn") @Size(max = 1000, message = "Tin nhắn tối đa 1000 ký tự") String body) { }
