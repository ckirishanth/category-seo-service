package com.krishlab.categoryseo.sitemap;

import static org.assertj.core.api.Assertions.assertThat;

import com.krishlab.categoryseo.seo.HreflangAlternate;
import com.krishlab.categoryseo.sitemap.SitemapPublisherService.SitemapUrlItem;
import com.krishlab.categoryseo.sitemap.SitemapPublisherService.UploadedShard;
import java.io.StringReader;
import java.time.Instant;
import java.util.List;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;

public class SitemapXmlRenderingTest {

  public static final String SITEMAP_NS = "http://www.sitemaps.org/schemas/sitemap/0.9";
  public static final String XHTML_NS = "http://www.w3.org/1999/xhtml";

  public static Document parseNamespaceAwareXml(String xml) throws Exception {
    DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
    factory.setNamespaceAware(true);
    factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
    factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
    factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
    factory.setXIncludeAware(false);
    factory.setExpandEntityReferences(false);
    try (StringReader reader = new StringReader(xml)) {
      return factory.newDocumentBuilder().parse(new InputSource(reader));
    }
  }

  @Test
  void rendersXhtmlHreflangLinksWithProperXmlEscaping() throws Exception {
    Instant updatedAt = Instant.parse("2026-12-19T12:34:56Z");
    SitemapUrlItem item =
        new SitemapUrlItem(
            "https://www.krishlab.de/de/produkt/a&b\"c<d>",
            updatedAt,
            List.of(
                new HreflangAlternate("de-AT", "https://www.krishlab.de/at/produkt/a&b"),
                new HreflangAlternate("de-DE", "https://www.krishlab.de/de/produkt/a&b\"c<d>")));

    List<String> shards =
        SitemapPublisherService.buildShardXmlDocuments(
            List.of(item), 50_000, SitemapProperties.DEFAULT_MAX_BYTES_PER_SHARD);

    assertThat(shards).hasSize(1);
    Document doc = parseNamespaceAwareXml(shards.getFirst());
    Element root = doc.getDocumentElement();
    assertThat(root.getLocalName()).isEqualTo("urlset");
    assertThat(root.getNamespaceURI()).isEqualTo(SITEMAP_NS);

    NodeList urls = doc.getElementsByTagNameNS(SITEMAP_NS, "url");
    assertThat(urls.getLength()).isEqualTo(1);
    Element urlEl = (Element) urls.item(0);
    assertThat(urlEl.getElementsByTagNameNS(SITEMAP_NS, "loc").item(0).getTextContent())
        .isEqualTo("https://www.krishlab.de/de/produkt/a&b\"c<d>");
    assertThat(urlEl.getElementsByTagNameNS(SITEMAP_NS, "lastmod").item(0).getTextContent())
        .isEqualTo("2026-12-19T12:34:56Z");

    NodeList links = urlEl.getElementsByTagNameNS(XHTML_NS, "link");
    assertThat(links.getLength()).isEqualTo(2);
    Element link0 = (Element) links.item(0);
    assertThat(link0.getAttribute("rel")).isEqualTo("alternate");
    assertThat(link0.getAttribute("hreflang")).isEqualTo("de-AT");
    assertThat(link0.getAttribute("href")).isEqualTo("https://www.krishlab.de/at/produkt/a&b");
    Element link1 = (Element) links.item(1);
    assertThat(link1.getAttribute("rel")).isEqualTo("alternate");
    assertThat(link1.getAttribute("hreflang")).isEqualTo("de-DE");
    assertThat(link1.getAttribute("href"))
        .isEqualTo("https://www.krishlab.de/de/produkt/a&b\"c<d>");
  }

  @Test
  void rollsOverShardWhenUncompressedByteLimitIsExceeded() {
    Instant ts = Instant.parse("2026-12-19T12:00:00Z");
    SitemapUrlItem item1 =
        new SitemapUrlItem("https://www.krishlab.de/de/produkt/" + "a".repeat(80), ts, List.of());
    SitemapUrlItem item2 =
        new SitemapUrlItem("https://www.krishlab.de/de/produkt/" + "b".repeat(80), ts, List.of());
    SitemapUrlItem item3 =
        new SitemapUrlItem("https://www.krishlab.de/de/produkt/" + "c".repeat(80), ts, List.of());

    // Header + footer + 1 item fits, 2 items exceed 420 bytes
    List<String> shards =
        SitemapPublisherService.buildShardXmlDocuments(List.of(item1, item2, item3), 50_000, 420);

    assertThat(shards).hasSize(3);
    assertThat(shards.get(0)).contains("a".repeat(80)).doesNotContain("b".repeat(80));
    assertThat(shards.get(1)).contains("b".repeat(80)).doesNotContain("c".repeat(80));
    assertThat(shards.get(2)).contains("c".repeat(80));
  }

  @Test
  void rendersIndexXmlWithVersionedShardPathsAndContentLastMod() throws Exception {
    Instant prodMod = Instant.parse("2026-12-19T10:00:00Z");
    Instant catMod = Instant.parse("2026-12-19T11:30:00Z");

    String indexXml =
        SitemapPublisherService.renderIndexXml(
            "https://www.krishlab.de/",
            List.of(
                new UploadedShard(
                    "sitemaps/de_DE/runs/20261219T120000Z/sitemap-products-0001.xml.gz", prodMod),
                new UploadedShard(
                    "sitemaps/de_DE/runs/20261219T120000Z/sitemap-categories-0001.xml.gz",
                    catMod)));

    Document doc = parseNamespaceAwareXml(indexXml);
    Element root = doc.getDocumentElement();
    assertThat(root.getLocalName()).isEqualTo("sitemapindex");
    assertThat(root.getNamespaceURI()).isEqualTo(SITEMAP_NS);

    NodeList sitemaps = doc.getElementsByTagNameNS(SITEMAP_NS, "sitemap");
    assertThat(sitemaps.getLength()).isEqualTo(2);
    Element sm0 = (Element) sitemaps.item(0);
    assertThat(sm0.getElementsByTagNameNS(SITEMAP_NS, "loc").item(0).getTextContent())
        .isEqualTo(
            "https://www.krishlab.de/sitemaps/de_DE/runs/20261219T120000Z/sitemap-products-0001.xml.gz");
    assertThat(sm0.getElementsByTagNameNS(SITEMAP_NS, "lastmod").item(0).getTextContent())
        .isEqualTo("2026-12-19T10:00:00Z");
    Element sm1 = (Element) sitemaps.item(1);
    assertThat(sm1.getElementsByTagNameNS(SITEMAP_NS, "loc").item(0).getTextContent())
        .isEqualTo(
            "https://www.krishlab.de/sitemaps/de_DE/runs/20261219T120000Z/sitemap-categories-0001.xml.gz");
    assertThat(sm1.getElementsByTagNameNS(SITEMAP_NS, "lastmod").item(0).getTextContent())
        .isEqualTo("2026-12-19T11:30:00Z");
  }

  @Test
  void resolveSitemapBaseUrlUsesPublicBaseUrlWithoutDoubleSlashesAndFallsBackWhenBlank() {
    String resolved =
        SitemapPublisherService.resolveSitemapBaseUrl(
            "https://www.krishlab.de", "https://cdn.krishlab.de/");
    String indexXml =
        SitemapPublisherService.renderIndexXml(
            resolved,
            List.of(
                new UploadedShard(
                    "sitemaps/de_DE/runs/20261219T120000Z/sitemap-products-0001.xml.gz",
                    Instant.parse("2026-12-19T10:00:00Z"))));

    assertThat(indexXml)
        .contains(
            "<loc>https://cdn.krishlab.de/sitemaps/de_DE/runs/20261219T120000Z/sitemap-products-0001.xml.gz</loc>")
        .doesNotContain("cdn.krishlab.de//sitemaps");
    assertThat(SitemapPublisherService.resolveSitemapBaseUrl("https://www.krishlab.de", "  "))
        .isEqualTo("https://www.krishlab.de");
    assertThat(SitemapPublisherService.resolveSitemapBaseUrl("https://www.krishlab.de", null))
        .isEqualTo("https://www.krishlab.de");
  }
}
