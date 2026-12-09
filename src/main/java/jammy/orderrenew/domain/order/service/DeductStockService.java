package jammy.orderrenew.domain.order.service;

import jammy.orderrenew.domain.order.model.dto.ProductInfo;
import jammy.orderrenew.domain.order.model.dto.RemainStockInfo;

import java.util.List;

public interface DeductStockService {

    Long decreaseStock(String optionCode, int quantity);
    List<RemainStockInfo> decreaseStocks (List<ProductInfo> request);

    void rollBackStock(String optionCode, int quantity);
    void rollBackStocks(List<ProductInfo> request);
}
