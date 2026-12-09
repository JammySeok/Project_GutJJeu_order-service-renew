package jammy.orderrenew.domain.order.service;

public interface KafkaService {

    String STOCK_UPDATE_TOPIC = "product-stock-update";

    void send(String topic, String key, Object message);
}
