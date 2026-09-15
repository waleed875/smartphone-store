package com.smartphonestore.sales;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.UUID;

public final class CustomerDtos {
    private CustomerDtos() {}
    public record CustomerInput(@NotBlank @Size(max=160) String name,@Size(max=30) String phone,
        @Size(max=30) String whatsapp,@Size(max=500) String address,@Size(max=1000) String notes) {}
    public record CustomerUpdate(@NotNull @Valid CustomerInput data,boolean active,@Min(0) long version) {}
    public record Customer(UUID id,String code,String name,String phone,String whatsapp,String address,String notes,boolean active,long version) {}
}
