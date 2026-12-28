package internship_registration.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CafeSettleResponse {
    private String cyberCafeId;
    private List<String> settledPaymentIds;
    private BigDecimal settledAmount;
    private BigDecimal unsettledCash;   // what the cafe still holds after this settlement
}