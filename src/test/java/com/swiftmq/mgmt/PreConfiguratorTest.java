/*
 * Copyright 2026 IIT Software GmbH
 *
 * IIT Software GmbH licenses this file to You under the Apache License, Version 2.0
 * (the "License"); you may not use this file except in compliance with
 * the License. You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 *
 */

package com.swiftmq.mgmt;

import org.dom4j.Document;
import org.dom4j.Element;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

public class PreConfiguratorTest {
    private static final String CONFIG_WITHOUT_LIST =
            "<router name=\"router1\" kernelpath=\"kernel\">" +
                    "<swiftlet name=\"sys$routing\" port=\"4001\">" +
                    "<connectors><connector name=\"c1\" hostname=\"localhost\"/></connectors>" +
                    "</swiftlet>" +
                    "<swiftlet name=\"sys$queuemanager\">" +
                    "<queues><queue name=\"testqueue\"/></queues>" +
                    "</swiftlet>" +
                    "</router>";

    private static final String CONFIG_WITH_LIST =
            "<router name=\"router1\">" +
                    "<swiftlet name=\"sys$routing\">" +
                    "<static-routes><static-route name=\"router2\"/><static-route name=\"router4\"/></static-routes>" +
                    "</swiftlet>" +
                    "</router>";

    private static Document parse(String xml) throws Exception {
        return XMLUtilities.createDocument(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
    }

    private static Document apply(String config, String changes) throws Exception {
        return new PreConfigurator(parse(config), parse(changes)).applyChanges();
    }

    private static Element swiftlet(Document doc, String name) {
        for (Element e : doc.getRootElement().elements("swiftlet")) {
            if (name.equals(e.attributeValue("name")))
                return e;
        }
        fail("Swiftlet " + name + " not found");
        return null;
    }

    private static Element singleStaticRoutes(Document doc) {
        List<Element> lists = swiftlet(doc, "sys$routing").elements("static-routes");
        assertEquals(1, lists.size(), "exactly one static-routes list expected");
        return lists.get(0);
    }

    private static List<String> routeNames(Element list) {
        return list.elements().stream().map(e -> e.getName() + ":" + e.attributeValue("name")).collect(Collectors.toList());
    }

    private static void assertNoOpAttributes(Element element) {
        assertNull(element.attribute("_op"), "_op left on " + element.getPath());
        for (Element child : element.elements())
            assertNoOpAttributes(child);
    }

    @Test
    public void addEntryCreatesMissingList() throws Exception {
        Document result = apply(CONFIG_WITHOUT_LIST,
                "<router><swiftlet name=\"sys$routing\"><static-routes>" +
                        "<static-route _op=\"add\" name=\"router3\"/>" +
                        "</static-routes></swiftlet></router>");
        Element routing = swiftlet(result, "sys$routing");
        assertTrue(routing.elements("static-route").isEmpty(), "static-route must not be a direct child of the swiftlet");
        Element list = singleStaticRoutes(result);
        assertEquals(List.of("static-route:router3"), routeNames(list));
        assertNoOpAttributes(result.getRootElement());
    }

    @Test
    public void clearAndAddCreatesMissingList() throws Exception {
        Document result = apply(CONFIG_WITHOUT_LIST,
                "<router><swiftlet name=\"sys$routing\"><static-routes _op=\"clear\">" +
                        "<static-route _op=\"add\" name=\"r1\"/>" +
                        "</static-routes></swiftlet></router>");
        assertTrue(swiftlet(result, "sys$routing").elements("static-route").isEmpty());
        assertEquals(List.of("static-route:r1"), routeNames(singleStaticRoutes(result)));
        assertNoOpAttributes(result.getRootElement());
    }

    @Test
    public void nestedMissingListsAreCreated() throws Exception {
        Document result = apply(CONFIG_WITHOUT_LIST,
                "<router><swiftlet name=\"sys$routing\"><filters><inbound>" +
                        "<filter _op=\"add\" name=\"f1\"/>" +
                        "</inbound></filters></swiftlet></router>");
        Element routing = swiftlet(result, "sys$routing");
        assertEquals(1, routing.elements("filters").size());
        Element inbound = routing.element("filters").element("inbound");
        assertNotNull(inbound);
        assertEquals(List.of("filter:f1"), routeNames(inbound));
    }

    @Test
    public void addOnMissingListItselfIsUnchanged() throws Exception {
        Document result = apply(CONFIG_WITHOUT_LIST,
                "<router><swiftlet name=\"sys$routing\"><static-routes _op=\"add\">" +
                        "<static-route name=\"r1\"/>" +
                        "</static-routes></swiftlet></router>");
        assertEquals(List.of("static-route:r1"), routeNames(singleStaticRoutes(result)));
        assertNoOpAttributes(result.getRootElement());
    }

    @Test
    public void addToExistingList() throws Exception {
        Document result = apply(CONFIG_WITH_LIST,
                "<router><swiftlet name=\"sys$routing\"><static-routes>" +
                        "<static-route _op=\"add\" name=\"router3\"/>" +
                        "</static-routes></swiftlet></router>");
        assertEquals(List.of("static-route:router2", "static-route:router4", "static-route:router3"),
                routeNames(singleStaticRoutes(result)));
    }

    @Test
    public void addExistingEntryIsNotDuplicated() throws Exception {
        Document result = apply(CONFIG_WITH_LIST,
                "<router><swiftlet name=\"sys$routing\"><static-routes>" +
                        "<static-route _op=\"add\" name=\"router2\"/>" +
                        "</static-routes></swiftlet></router>");
        assertEquals(List.of("static-route:router2", "static-route:router4"), routeNames(singleStaticRoutes(result)));
    }

    @Test
    public void clearAndAddOnExistingList() throws Exception {
        Document result = apply(CONFIG_WITH_LIST,
                "<router><swiftlet name=\"sys$routing\"><static-routes _op=\"clear\">" +
                        "<static-route _op=\"add\" name=\"r1\"/>" +
                        "</static-routes></swiftlet></router>");
        assertEquals(List.of("static-route:r1"), routeNames(singleStaticRoutes(result)));
    }

    @Test
    public void removeExistingEntry() throws Exception {
        Document result = apply(CONFIG_WITH_LIST,
                "<router><swiftlet name=\"sys$routing\"><static-routes>" +
                        "<static-route _op=\"remove\" name=\"router2\"/>" +
                        "</static-routes></swiftlet></router>");
        assertEquals(List.of("static-route:router4"), routeNames(singleStaticRoutes(result)));
    }

    @Test
    public void replaceExistingEntry() throws Exception {
        Document result = apply(CONFIG_WITH_LIST,
                "<router><swiftlet name=\"sys$routing\"><static-routes>" +
                        "<static-route _op=\"replace\" name=\"router2\" extra=\"x\"/>" +
                        "</static-routes></swiftlet></router>");
        Element list = singleStaticRoutes(result);
        assertEquals(2, list.elements().size());
        Element replaced = list.elements().stream()
                .filter(e -> "router2".equals(e.attributeValue("name"))).findFirst().orElseThrow();
        assertEquals("x", replaced.attributeValue("extra"));
        assertNull(replaced.attribute("_op"));
    }

    @Test
    public void noSideEffectsOnOtherElements() throws Exception {
        Document result = apply(CONFIG_WITHOUT_LIST,
                "<router><swiftlet name=\"sys$routing\" port=\"4002\"><static-routes>" +
                        "<static-route _op=\"add\" name=\"router3\"/>" +
                        "</static-routes></swiftlet></router>");
        Element root = result.getRootElement();
        assertEquals("router1", root.attributeValue("name"));
        assertEquals("kernel", root.attributeValue("kernelpath"));
        assertEquals(2, root.elements().size());

        Element routing = swiftlet(result, "sys$routing");
        assertEquals("4002", routing.attributeValue("port"), "swiftlet attribute from change must be applied");
        assertEquals(2, routing.attributeCount());
        // Only the missing list has been added
        assertEquals(List.of("connectors:null", "static-routes:null"), routeNames(routing));
        Element connector = routing.element("connectors").element("connector");
        assertEquals("c1", connector.attributeValue("name"));
        assertEquals("localhost", connector.attributeValue("hostname"));
        assertEquals(1, routing.element("connectors").elements().size());

        Element qm = swiftlet(result, "sys$queuemanager");
        assertEquals(1, qm.attributeCount());
        assertEquals(1, qm.elements().size());
        assertEquals(List.of("queue:testqueue"), routeNames(qm.element("queues")));
    }
}
