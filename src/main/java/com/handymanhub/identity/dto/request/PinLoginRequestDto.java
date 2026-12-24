package com.handymanhub.identity.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

public class PinLoginRequestDto {

    @NotBlank(message = "Phone is required")
    @Pattern(regexp = "^[6-9]\\d{9}$", message = "Phone must be a 10-digit mobile number")
    private String phone;

    @NotBlank(message = "PIN is required")
    @Pattern(regexp = "^\\d{6}$", message = "PIN must be 6 digits")
    private String pin;

    public String getPhone()               { return phone; }
    public void setPhone(String phone)     { this.phone = phone; }
    public String getPin()                 { return pin; }
    public void setPin(String pin)         { this.pin = pin; }
}
