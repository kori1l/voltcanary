## Decision

Keep identity resolution in the source owner. For Modbus TCP compare normalized host, port and unit. For HSL compare transport mode and external vehicle ID. Treat matching HTTP polling URLs and OPC UA endpoint URLs as candidates because the endpoint can serve multiple devices. A connector without sufficient identity parameters supplies no match. Lookup compares stored configuration without opening connections.

The current account comes from the authenticated user. Only return matching device and source references from that account. Source create and update use the existing owner lock to serialize strong identity checks with writes. Existing source rows are evaluated directly.

The HSL worker can share an upstream subscription across accounts. It keeps reservations, ingestion tokens and delivery state per account binding.

The assistant checks the owner registry during command preparation before saving a review. The device command carries an optional typed HSL target separate from display fields. A planned HSL connection requires verified target parameters before review. A server-authorized match is a waiting-for-input result with saved device references, no review, and no automatic retry. The console renders links from those references. A fresh create without a connection checks its prepared name and type within the owner account.
