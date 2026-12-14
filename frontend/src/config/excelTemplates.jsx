/**
 * This file should be used to determine the order of every excel file so that every excel uploaded is following a standard layout.
 */

export const EXCEL_TEMPLATES = {
    // Your new layout columns
    INVENTORY: ["No", "SKU Code", "Category", "Inventory Name", "Location", "Quantity", "Supplier"], 
    USER: ["No", "Username", "Email", "Role", "Department", "Status"],
    INBOUND: ["No", "InboundID", "Reference",  "DateReceived", "SKU", "Quantity", "Location","Remarks"],
    OUTBOUND: ["No", "OutboundID", "Reference", "DateShipped", "SKU", "Quantity",  "Destination", "Remarks"]
};