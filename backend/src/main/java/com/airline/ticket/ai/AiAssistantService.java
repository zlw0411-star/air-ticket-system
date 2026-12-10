package com.airline.ticket.ai;

import com.airline.ticket.common.PageResult;
import com.airline.ticket.flight.FlightService;
import com.airline.ticket.flight.FlightVO;
import com.airline.ticket.security.AuthUser;
import com.airline.ticket.user.VipLevel;
import com.airline.ticket.user.VipLevelService;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.retry.annotation.Retry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * 可操作式 AI 航旅助手：
 * - 返回自然语言解答 + 结构化 FlightCard 列表，前端直接渲染可一键跳转选座的航班卡片。
 * - 支持按“最便宜/低价”、“最早”排序；配置任意 OpenAI 兼容 API Key 时启用大模型增强，外层由 Resilience4j 熔断保护。
 */
@Service
public class AiAssistantService {
    private static final Logger log = LoggerFactory.getLogger(AiAssistantService.class);
    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("MM-dd HH:mm");

    private final AiProperties aiProperties;
    private final FlightService flightService;
    private final VipLevelService vipLevelService;
    private final RestClient.Builder restClientBuilder;

    public AiAssistantService(AiProperties aiProperties,
                              FlightService flightService,
                              VipLevelService vipLevelService,
                              RestClient.Builder restClientBuilder) {
        this.aiProperties = aiProperties;
        this.flightService = flightService;
        this.vipLevelService = vipLevelService;
        this.restClientBuilder = restClientBuilder;
    }

    public Map<String, Object> status() {
        return Map.of(
                "enabled", aiProperties.isEnabled(),
                "mode", aiProperties.hasExternalLlm() ? "LLM_ENHANCED" : "LOCAL_TOOL_ROUTER",
                "model", aiProperties.hasExternalLlm() ? aiProperties.getModel() : "built-in-airline-tools"
        );
    }

    @CircuitBreaker(name = "aiAssistant", fallbackMethod = "fallbackChat")
    @Retry(name = "aiAssistant")
    public ChatReply chat(String message) {
        if (!StringUtils.hasText(message)) {
            return new ChatReply("你好！我是航空订票 AI 助手，可以帮你查询实时航班、试算会员折后价或解答退改签规则。",
                    "LOCAL_TOOL_ROUTER", List.of(), List.of());
        }
        AuthUser user = currentUserOrNull();
        VipLevel vip = user != null ? vipLevelService.resolveForUser(user.getId()) : vipLevelService.defaultLevel();
        List<String> toolsUsed = new ArrayList<>();
        List<FlightCard> cards = new ArrayList<>();
        String toolContext = gatherToolContext(message, vip, toolsUsed, cards);

        if (!aiProperties.hasExternalLlm()) {
            return new ChatReply(buildLocalAnswer(vip, toolContext, cards), "LOCAL_TOOL_ROUTER", toolsUsed, cards);
        }

        String systemPrompt = """
                你是专业、简洁的航空订票智能助手。请严格基于以下系统实时查询到的工具数据回答用户，不要编造航班号或价格：
                %s
                """.formatted(toolContext);

        RestClient client = restClientBuilder
                .baseUrl(aiProperties.getBaseUrl())
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + aiProperties.getApiKey())
                .defaultHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                .build();

        Map<String, Object> body = Map.of(
                "model", aiProperties.getModel(),
                "temperature", 0.3,
                "messages", List.of(
                        Map.of("role", "system", "content", systemPrompt),
                        Map.of("role", "user", "content", message)
                )
        );

        @SuppressWarnings("unchecked")
        Map<String, Object> resp = client.post()
                .uri("/chat/completions")
                .body(body)
                .retrieve()
                .body(Map.class);

        String content = extractContent(resp);
        if (!StringUtils.hasText(content)) {
            return new ChatReply(buildLocalAnswer(vip, toolContext, cards), "LOCAL_TOOL_ROUTER", toolsUsed, cards);
        }
        return new ChatReply(content, "LLM_ENHANCED", toolsUsed, cards);
    }

    @SuppressWarnings("unused")
    public ChatReply fallbackChat(String message, Throwable ex) {
        log.warn("AI assistant fallback triggered: {}", ex.getMessage());
        AuthUser user = currentUserOrNull();
        VipLevel vip = user != null ? vipLevelService.resolveForUser(user.getId()) : vipLevelService.defaultLevel();
        List<String> toolsUsed = new ArrayList<>();
        List<FlightCard> cards = new ArrayList<>();
        String toolContext = gatherToolContext(message == null ? "" : message, vip, toolsUsed, cards);
        return new ChatReply(buildLocalAnswer(vip, toolContext, cards), "FALLBACK_LOCAL", toolsUsed, cards);
    }

    private String gatherToolContext(String message, VipLevel vip, List<String> toolsUsed, List<FlightCard> cards) {
        StringBuilder sb = new StringBuilder();
        sb.append("当前会员等级：").append(vip.getName())
                .append("（").append(vip.getCode()).append("），购票享 ")
                .append(vip.getDiscountRate().multiply(new BigDecimal("100")).intValue()).append("% 折扣。\n");
        toolsUsed.add("vip_profile");

        List<String> cities = flightService.cities();
        List<String> matchedCities = cities.stream()
                .filter(message::contains)
                .sorted(Comparator.comparingInt(message::indexOf))
                .toList();

        if (matchedCities.size() >= 2 || message.contains("航班") || message.contains("机票")
                || message.contains("飞") || message.contains("便宜") || message.contains("商务舱")) {
            // 若用户明确问“某地飞某地”但未匹配到任何已开通城市，直接告知无该航线而非返回无关航班
            if (matchedCities.isEmpty() && message.contains("飞") && !message.contains("航班") && !message.contains("便宜")) {
                toolsUsed.add("search_flights");
                sb.append("暂未查到该航线的在售航班，目前支持的城市包括：")
                        .append(String.join("、", cities)).append("。\n");
                return sb.toString();
            }
            String dep = matchedCities.size() >= 1 ? matchedCities.get(0) : null;
            String arr = matchedCities.size() >= 2 ? matchedCities.get(1) : null;
            PageResult<FlightVO> pageResult = flightService.search(dep, arr, null, 1, 20);
            List<FlightVO> flights = new ArrayList<>(pageResult != null && pageResult.getRecords() != null ? pageResult.getRecords() : List.of());

            if (message.contains("便宜") || message.contains("低价") || message.contains("实惠")) {
                flights.sort(Comparator.comparing(f -> f.getEconomyPrice() != null ? f.getEconomyPrice() : BigDecimal.valueOf(999999)));
                toolsUsed.add("sort_lowest_price");
            } else if (message.contains("最早")) {
                flights.sort(Comparator.comparing(FlightVO::getDepartureTime, Comparator.nullsLast(Comparator.naturalOrder())));
                toolsUsed.add("sort_earliest");
            }
            toolsUsed.add("search_flights");

            if (flights.isEmpty()) {
                sb.append("暂未查到匹配航线的在售航班，可尝试更换出发/到达城市。\n");
            } else {
                sb.append("为您查到 ").append(flights.size()).append(" 班在售航班，以下展示推荐前 ")
                        .append(Math.min(4, flights.size())).append(" 班（可直接点击下方卡片选座购票）：\n");
                flights.stream().limit(4).forEach(f -> {
                    BigDecimal eco = f.getEconomyPrice();
                    BigDecimal vipEco = eco != null ? eco.multiply(vip.getDiscountRate()).setScale(2, RoundingMode.HALF_UP) : null;
                    BigDecimal biz = f.getBusinessPrice();
                    BigDecimal vipBiz = biz != null ? biz.multiply(vip.getDiscountRate()).setScale(2, RoundingMode.HALF_UP) : null;
                    String depTime = f.getDepartureTime() != null ? FMT.format(f.getDepartureTime()) : "-";
                    cards.add(new FlightCard(
                            f.getId(), f.getFlightNo(), f.getAirline(),
                            f.getDepartureCity(), f.getArrivalCity(), depTime,
                            eco, vipEco, biz, vipBiz,
                            f.getEconomyAvailable(), f.getBusinessAvailable()
                    ));
                    sb.append(String.format("- %s (%s) %s→%s %s | 经济舱 ¥%s→¥%s (余%d)\n",
                            f.getFlightNo(), f.getAirline(), f.getDepartureCity(), f.getArrivalCity(),
                            depTime, eco, vipEco, f.getEconomyAvailable()));
                });
            }
        }

        if (message.contains("退") || message.contains("改签") || message.contains("规则") || message.contains("超时")) {
            toolsUsed.add("refund_reschedule_policy");
            sb.append("\n退改签与支付规则：\n");
            sb.append("• 下单锁座 15 分钟内完成航空钱包支付，超时由延时队列自动释放余票。\n");
            sb.append("• 退票：起飞前 ≥24h 全额退；2~24h 退 80%；<2h 退 50%，原路退回钱包。\n");
            sb.append("• 改签：起飞前 ≥2h 可改签，按订单会员折扣自动补差或退差。");
        }
        return sb.toString();
    }

    private String buildLocalAnswer(VipLevel vip, String toolContext, List<FlightCard> cards) {
        if (!cards.isEmpty()) {
            return toolContext.trim();
        }
        return toolContext.trim() + "\n\n可试试问我：「北京飞上海最便宜的航班」或「退票怎么扣费」。";
    }

    @SuppressWarnings("unchecked")
    private String extractContent(Map<String, Object> resp) {
        if (resp == null || !(resp.get("choices") instanceof List<?> choices) || choices.isEmpty()) {
            return null;
        }
        Object first = choices.get(0);
        if (first instanceof Map<?, ?> choiceMap && choiceMap.get("message") instanceof Map<?, ?> msgMap) {
            Object content = msgMap.get("content");
            return content != null ? content.toString() : null;
        }
        return null;
    }

    private AuthUser currentUserOrNull() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof AuthUser u) {
            return u;
        }
        return null;
    }

    public record FlightCard(
            Long flightId,
            String flightNo,
            String airline,
            String departureCity,
            String arrivalCity,
            String departureTime,
            BigDecimal economyPrice,
            BigDecimal vipEconomyPrice,
            BigDecimal businessPrice,
            BigDecimal vipBusinessPrice,
            Integer economyAvailable,
            Integer businessAvailable
    ) {}

    public record ChatReply(String reply, String mode, List<String> toolsUsed, List<FlightCard> flights) {}
}
