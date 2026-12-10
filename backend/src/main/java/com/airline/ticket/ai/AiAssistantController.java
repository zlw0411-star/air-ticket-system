package com.airline.ticket.ai;

import com.airline.ticket.common.ApiResponse;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/ai")
public class AiAssistantController {
    private final AiAssistantService aiAssistantService;

    public AiAssistantController(AiAssistantService aiAssistantService) {
        this.aiAssistantService = aiAssistantService;
    }

    @GetMapping("/status")
    public ApiResponse<Map<String, Object>> status() {
        return ApiResponse.ok(aiAssistantService.status());
    }

    @PostMapping("/chat")
    public ApiResponse<AiAssistantService.ChatReply> chat(@RequestBody ChatReq req) {
        return ApiResponse.ok(aiAssistantService.chat(req != null ? req.message() : ""));
    }

    public record ChatReq(String message) {}
}
