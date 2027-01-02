"use client";

import { CustomerGate } from "@/components/customer/CustomerScreen";
import { CustomerHome } from "@/components/customer/home/CustomerHome";

/** The customer's services home: where to start hiring a worker. */
export default function CustomerHomePage() {
  return (
    <CustomerGate>
      <CustomerHome />
    </CustomerGate>
  );
}
