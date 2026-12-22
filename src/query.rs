//! A selector is compiled once per search, then evaluated once per palette entry.
use crate::world::Block;
use anyhow::{Result, bail, ensure};
use std::collections::BTreeMap;

const GROUPS: &str = include_str!("../bridge/src/main/resources/asymptotic-groups.txt");

pub fn groups() -> impl Iterator<Item = &'static str> {
    GROUPS
        .lines()
        .filter_map(|row| row.split_whitespace().next())
}

pub struct Query {
    ids: Vec<String>,
    state: BTreeMap<String, String>,
}

impl Query {
    pub fn parse(input: &str) -> Result<Self> {
        let input = input.trim().to_ascii_lowercase();
        let mut state = BTreeMap::new();
        let token = |s: &str| {
            !s.is_empty()
                && s.bytes()
                    .all(|b| b.is_ascii_alphanumeric() || b"._-".contains(&b))
        };
        let name = if let Some((name, properties)) = input.split_once('[') {
            let Some(properties) = properties.strip_suffix(']') else {
                bail!("Close the state filter with ]")
            };
            for item in properties.split(',') {
                let Some((k, v)) = item.split_once('=') else {
                    bail!("Use property=value")
                };
                let (k, v) = (k.trim(), v.trim());
                ensure!(token(k) && token(v), "Invalid property or value");
                ensure!(
                    state.insert(k.to_owned(), v.to_owned()).is_none(),
                    "Duplicate property"
                );
            }
            name.trim()
        } else {
            input.as_str()
        };
        let ids = if let Some(group) = name.strip_prefix('#') {
            let Some(row) = GROUPS.lines().find(|row| {
                row.split_whitespace()
                    .next()
                    .is_some_and(|g| g.eq_ignore_ascii_case(group))
            }) else {
                bail!("Unknown group. Use #valuables, #storage, #redstone, #portals or #spawners")
            };
            row.split_whitespace()
                .skip(1)
                .map(|id| format!("minecraft:{id}"))
                .collect()
        } else {
            let (namespace, path) = name.split_once(':').unwrap_or(("minecraft", name));
            ensure!(
                token(namespace) && path.split('/').all(token),
                "Invalid block ID"
            );
            vec![format!("{namespace}:{path}")]
        };
        Ok(Self { ids, state })
    }
    pub fn matches(&self, block: &Block) -> bool {
        self.ids.contains(&block.name)
            && self
                .state
                .iter()
                .all(|(k, v)| block.properties.get(k) == Some(v))
    }
}
