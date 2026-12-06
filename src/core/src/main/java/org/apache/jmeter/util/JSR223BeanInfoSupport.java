/*
 * Licensed to the Apache Software Foundation (ASF) under one or more
 * contributor license agreements.  See the NOTICE file distributed with
 * this work for additional information regarding copyright ownership.
 * The ASF licenses this file to you under the Apache License, Version 2.0
 * (the "License"); you may not use this file except in compliance with
 * the License.  You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package org.apache.jmeter.util;

import java.beans.IndexedPropertyDescriptor;
import java.beans.IntrospectionException;
import java.beans.PropertyDescriptor;
import java.util.Arrays;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.List;
import java.util.ListResourceBundle;
import java.util.Locale;
import java.util.Map;
import java.util.ResourceBundle;

import javax.script.ScriptEngineFactory;
import javax.script.ScriptEngineManager;

import org.apache.jmeter.gui.util.JSR223Completion;
import org.apache.jmeter.testbeans.TestBean;

/**
 * Parent class to handle common GUI design for JSR223 test elements
 */
public abstract class JSR223BeanInfoSupport extends ScriptingBeanInfoSupport {

    private static final String[] LANGUAGE_TAGS;

    /**
     * Will be removed in next version following 3.2
     * @deprecated use {@link JSR223BeanInfoSupport#getLanguageNames()}
     */
    @Deprecated
    public static final String[][] LANGUAGE_NAMES; // NOSONAR Kept for backward compatibility

    private static final String[][] CONSTANT_LANGUAGE_NAMES;

    static {
        Map<String, ScriptEngineFactory> nameMap = new HashMap<>();
        ScriptEngineManager sem = new ScriptEngineManager();
        final List<ScriptEngineFactory> engineFactories = sem.getEngineFactories();
        for(ScriptEngineFactory fact : engineFactories){
            List<String> names = fact.getNames();
            for(String shortName : names) {
                nameMap.put(shortName.toLowerCase(Locale.ENGLISH), fact);
            }
        }
        LANGUAGE_TAGS = nameMap.keySet().toArray(new String[nameMap.size()]);
        Arrays.sort(LANGUAGE_TAGS);
        CONSTANT_LANGUAGE_NAMES = new String[nameMap.size()][2];
        int i = 0;
        for(Map.Entry<String, ScriptEngineFactory> me : nameMap.entrySet()) {
            final String key = me.getKey();
            CONSTANT_LANGUAGE_NAMES[i][0] = key;
            final ScriptEngineFactory fact = me.getValue();
            CONSTANT_LANGUAGE_NAMES[i++][1] = key +
                    "     (" // $NON-NLS-1$
                    + fact.getLanguageName() + " " + fact.getLanguageVersion()  // $NON-NLS-1$
                    + " / "  // $NON-NLS-1$
                    + fact.getEngineName() + " " + fact.getEngineVersion() // $NON-NLS-1$
                    + ")";   // $NON-NLS-1$
        }

        LANGUAGE_NAMES = getLanguageNames(); // NOSONAR Kept for backward compatibility
    }

    private static final ResourceBundle NAME_BUNDLE = new ListResourceBundle() {
        @Override
        protected Object[][] getContents() {
            return CONSTANT_LANGUAGE_NAMES;
        }
    };

    // BeanInfoSupport calls getPropertyDescriptors() while its constructor runs.
    // Do not initialize this field explicitly: that would overwrite the cache after super().
    private PropertyDescriptor[] propertyDescriptors;

    /**
     * Preserve the original JVM constructor for already-compiled plugins.
     *
     * @param beanClass class of the TestBean
     */
    protected JSR223BeanInfoSupport(Class<? extends TestBean> beanClass) {
        this(beanClass, new JSR223Completion.Binding[0]);
    }

    protected JSR223BeanInfoSupport(Class<? extends TestBean> beanClass, JSR223Completion.Binding... bindings) {
        super(beanClass, LANGUAGE_TAGS, NAME_BUNDLE);
        if (bindings.length > 0) {
            property("script").setValue(JSR223Completion.BINDINGS_PROPERTY, bindings.clone());
        }
    }

    @Override
    public PropertyDescriptor[] getPropertyDescriptors() {
        if (propertyDescriptors == null) {
            // Introspector can share inherited descriptors between JSR223 element classes.
            propertyDescriptors = super.getPropertyDescriptors().clone();
            for (int i = 0; i < propertyDescriptors.length; i++) {
                if ("script".equals(propertyDescriptors[i].getName())) { // $NON-NLS-1$
                    propertyDescriptors[i] = copyPropertyDescriptor(propertyDescriptors[i]);
                }
            }
        }
        return propertyDescriptors;
    }

    private static PropertyDescriptor copyPropertyDescriptor(PropertyDescriptor descriptor) {
        try {
            PropertyDescriptor copy;
            if (descriptor instanceof IndexedPropertyDescriptor indexedDescriptor) {
                copy = new IndexedPropertyDescriptor(descriptor.getName(), descriptor.getReadMethod(),
                        descriptor.getWriteMethod(), indexedDescriptor.getIndexedReadMethod(),
                        indexedDescriptor.getIndexedWriteMethod());
            } else {
                copy = new PropertyDescriptor(descriptor.getName(), descriptor.getReadMethod(),
                        descriptor.getWriteMethod());
            }
            copy.setDisplayName(descriptor.getDisplayName());
            copy.setShortDescription(descriptor.getShortDescription());
            copy.setExpert(descriptor.isExpert());
            copy.setHidden(descriptor.isHidden());
            copy.setPreferred(descriptor.isPreferred());
            copy.setBound(descriptor.isBound());
            copy.setConstrained(descriptor.isConstrained());
            copy.setPropertyEditorClass(descriptor.getPropertyEditorClass());
            Enumeration<String> attributeNames = descriptor.attributeNames();
            while (attributeNames.hasMoreElements()) {
                String attributeName = attributeNames.nextElement();
                copy.setValue(attributeName, descriptor.getValue(attributeName));
            }
            return copy;
        } catch (IntrospectionException e) {
            throw new IllegalStateException("Unable to copy property descriptor " + descriptor.getName(), e);
        }
    }

    /**
     * @return String array of 2 columns array containing Script engine short name / Script Language details
     */
    public static final String[][] getLanguageNames() {
        return CONSTANT_LANGUAGE_NAMES.clone();
    }

}
