//! LAN discovery over mDNS (`_anox._udp.local.`).
//!
//! Advertises the host name, control port, UDP input port, protocol version, and the SHA-256
//! fingerprint (`pin`) of the host's public key so the Android client can discover hosts
//! without manual IP entry and verify host identity before trusting a connection.

use std::collections::HashMap;
use std::net::IpAddr;

use mdns_sd::{ServiceDaemon, ServiceInfo};
use tracing::{debug, warn};

pub const SERVICE_TYPE: &str = "_anox._udp.local.";

pub struct MdnsAdvertiser {
    daemon: ServiceDaemon,
    fullname: String,
}

impl MdnsAdvertiser {
    pub fn start(
        host_name: &str,
        control_port: u16,
        input_port: u16,
        pin: &str,
        protocol: u16,
        primary_ip: Option<IpAddr>,
    ) -> anyhow::Result<Self> {
        let daemon = ServiceDaemon::new()?;
        let instance = sanitize_instance(host_name);
        let host_fqdn = format!("{instance}.local.");

        let mut props = HashMap::new();
        props.insert("name".to_string(), host_name.to_string());
        props.insert("pin".to_string(), pin.to_string());
        props.insert("proto".to_string(), protocol.to_string());
        props.insert("udp_port".to_string(), input_port.to_string());
        if let Some(ip) = primary_ip {
            props.insert("ip".to_string(), ip.to_string());
        }

        let ip_str = primary_ip.map(|ip| ip.to_string()).unwrap_or_default();
        let mut service = ServiceInfo::new(
            SERVICE_TYPE,
            &instance,
            &host_fqdn,
            &ip_str,
            control_port,
            Some(props),
        )?;
        if primary_ip.is_none() {
            service = service.enable_addr_auto();
        }

        let fullname = service.get_fullname().to_string();
        daemon.register(service)?;
        debug!(%fullname, control_port, input_port, "mDNS service registered");

        Ok(Self { daemon, fullname })
    }
}

impl Drop for MdnsAdvertiser {
    fn drop(&mut self) {
        if let Err(err) = self.daemon.unregister(&self.fullname) {
            warn!(%err, "failed to unregister mDNS service");
        }
        let _ = self.daemon.shutdown();
    }
}

fn sanitize_instance(name: &str) -> String {
    let cleaned: String = name
        .chars()
        .map(|c| if c.is_ascii_alphanumeric() || c == '-' { c } else { '-' })
        .collect();
    let trimmed = cleaned.trim_matches('-');
    if trimmed.is_empty() {
        "anox-host".to_string()
    } else {
        trimmed.chars().take(48).collect()
    }
}
