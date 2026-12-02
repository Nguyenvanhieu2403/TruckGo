package com.truckgo.payment;

import com.truckgo.common.response.ApiResponse;
import com.truckgo.security.AuthenticatedUser;
import jakarta.servlet.http.HttpServletRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/admin/finance/commission-rules")
@PreAuthorize("hasRole('ADMIN')")
@SecurityRequirement(name = "bearerAuth")
@Tag(name = "Admin Finance", description = "Hoa hồng theo loại xe / khu vực")
public class CommissionRuleController {
    public record RulesView(BigDecimal defaultRate, FinanceProperties.SplitMode splitMode, List<CommissionPolicy.RuleView> rules) { }

    private final CommissionPolicy policy;
    private final FinanceProperties properties;

    public CommissionRuleController(CommissionPolicy policy, FinanceProperties properties) {
        this.policy = policy;
        this.properties = properties;
    }

    @GetMapping
    @Operation(summary = "Danh sách quy tắc hoa hồng và tỉ lệ mặc định")
    public ApiResponse<RulesView> list(HttpServletRequest request) {
        return ok(new RulesView(policy.defaultRate(), properties.splitMode(), policy.list()), request);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Thêm quy tắc (để trống loại xe hoặc tỉnh = áp dụng cho tất cả)")
    public ApiResponse<CommissionPolicy.RuleView> create(@AuthenticationPrincipal AuthenticatedUser me, @RequestBody CommissionPolicy.RuleCommand body, HttpServletRequest request) {
        return ok(policy.create(me.id(), body), request);
    }

    @PutMapping("/{id}")
    @Operation(summary = "Sửa hoặc tắt quy tắc; chỉ áp dụng cho thanh toán mở sau thời điểm sửa")
    public ApiResponse<CommissionPolicy.RuleView> update(@AuthenticationPrincipal AuthenticatedUser me, @PathVariable UUID id, @RequestBody CommissionPolicy.RuleCommand body, HttpServletRequest request) {
        return ok(policy.update(me.id(), id, body), request);
    }

    private static <T> ApiResponse<T> ok(T data, HttpServletRequest request) {
        return ApiResponse.success("Request completed successfully", data, request.getRequestURI());
    }
}
