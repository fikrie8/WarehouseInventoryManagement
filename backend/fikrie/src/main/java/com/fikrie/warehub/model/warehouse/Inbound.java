package com.fikrie.warehub.model.warehouse;

import com.fasterxml.jackson.annotation.JsonBackReference;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.persistence.*;
import lombok.Data;

import java.util.Date;

@Entity
@Data
@Table( name = "inbound",
        uniqueConstraints={
                @UniqueConstraint(columnNames = "id"),
                @UniqueConstraint(columnNames = "reference")
        })
public class Inbound {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(unique = true)
    private int id;
    @Column(unique = true)
    private String reference;
    @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd", timezone = "Asia/Kuala_Lumpur")
    private Date dateReceived;
    @ManyToOne
    @JoinColumn(name = "product_sku", referencedColumnName = "sku", nullable = false)
    @JsonBackReference
    private Inventory inventory;
    private int quantity;
    private String location;
    private String remarks;

    @JsonProperty("productSku")
    public String getProductSku() {
        if(inventory.getSku() != null) {
            return inventory.getSku();
        }
        return null;
    }
}
