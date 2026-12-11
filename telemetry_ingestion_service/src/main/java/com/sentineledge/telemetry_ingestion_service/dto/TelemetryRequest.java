package com.sentineledge.telemetry_ingestion_service.dto;


import lombok.Data;

// definesc ce trimite un gateaway la POST /api/telemetry
@Data
public class TelemetryRequest {
    private String attackType;
    private String severity;
    private String sourceIp;
    private Integer targetPort;
    private Double packetRate;
    private Double confidence; // scorul de incredere al detectiei
}
// in mod automat, Lombok va genera gettere settere si metode
// necesare bibliotecii Jackson pentru a deserializa JSON-ul primit in obiect JAVA

