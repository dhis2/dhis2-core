/*
 * Copyright (c) 2004-2022, University of Oslo
 * All rights reserved.
 *
 * Redistribution and use in source and binary forms, with or without
 * modification, are permitted provided that the following conditions are met:
 *
 * 1. Redistributions of source code must retain the above copyright notice, this
 * list of conditions and the following disclaimer.
 *
 * 2. Redistributions in binary form must reproduce the above copyright notice,
 * this list of conditions and the following disclaimer in the documentation
 * and/or other materials provided with the distribution.
 *
 * 3. Neither the name of the copyright holder nor the names of its contributors 
 * may be used to endorse or promote products derived from this software without
 * specific prior written permission.
 *
 * THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS "AS IS" AND
 * ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE IMPLIED
 * WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE ARE
 * DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT OWNER OR CONTRIBUTORS BE LIABLE FOR
 * ANY DIRECT, INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR CONSEQUENTIAL DAMAGES
 * (INCLUDING, BUT NOT LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES;
 * LOSS OF USE, DATA, OR PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND ON
 * ANY THEORY OF LIABILITY, WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT
 * (INCLUDING NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE OF THIS
 * SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE.
 */
package org.hisp.dhis.common;

import java.util.Collection;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.annotation.CheckForNull;
import javax.annotation.Nonnull;
import org.hisp.dhis.user.User;
import org.hisp.dhis.user.UserDetails;

/**
 * @author Lars Helge Overland
 */
public interface IdentifiableObjectStore<T> extends GenericStore<T> {
  /**
   * Saves the given object instance.
   *
   * @param object the object instance.
   * @param clearSharing indicates whether to clear all sharing related properties.
   */
  void save(@Nonnull T object, boolean clearSharing);

  void save(@Nonnull T object, @Nonnull UserDetails userDetails, boolean clearSharing);

  /**
   * Updates the given object instance.
   *
   * @param object the object instance.
   * @param userDetails User
   */
  void update(@Nonnull T object, @Nonnull UserDetails userDetails);

  /**
   * Merges the given object instance.
   *
   * @param object the object instance.
   * @param userDetails User
   */
  void merge(@Nonnull T object, @Nonnull UserDetails userDetails);

  /**
   * Update object. Bypasses the ACL system.
   *
   * @param object Object update
   */
  void updateNoAcl(@Nonnull T object);

  /**
   * Removes the given object instance.
   *
   * @param object the object instance to delete.
   */
  @Override
  void delete(@Nonnull T object);

  /**
   * Retrieves the object with the given UID, or null if no object exists.
   *
   * @param uid the UID.
   * @return the object with the given UID.
   */
  @CheckForNull
  T getByUid(@Nonnull String uid);

  /**
   * Retrieves the object with the given UID, or null if no object exists.
   *
   * @param uid the UID.
   * @return the object with the given UID.
   */
  @CheckForNull
  T getByUid(@Nonnull UID uid);

  /**
   * Retrieves the object with the given UID, throws exception if no object exists.
   *
   * @param uid the UID.
   * @return the object with the given UID.
   * @throws IllegalQueryException if no object exists.
   */
  @Nonnull
  T loadByUid(@Nonnull String uid);

  /**
   * Retrieves the object with the given uid. Bypasses the ACL system.
   *
   * @param uid the uid.
   * @return the object with the given uid.
   */
  @CheckForNull
  T getByUidNoAcl(@Nonnull String uid);

  /**
   * Retrieves the object with the given code. Bypasses the ACL system.
   *
   * @param code the code.
   * @return the object with the given code.
   */
  @CheckForNull
  T getByCodeNoAcl(@Nonnull String code);

  /**
   * Retrieves the object with the given name.
   *
   * @param name the name.
   * @return the object with the given name.
   */
  @CheckForNull
  T getByName(@Nonnull String name);

  /**
   * Retrieves the object with the given code, or null if no object exists.
   *
   * @param code the code.
   * @return the object with the given code.
   */
  @CheckForNull
  T getByCode(@Nonnull String code);

  /**
   * Retrieves the object with the given code, throws exception if no object exists.
   *
   * @param code the code.
   * @return the object with the given code.
   * @throws IllegalQueryException if no object exists.
   */
  @Nonnull
  T loadByCode(@Nonnull String code);

  /**
   * Retrieves the attribute value associated with the unique attribute and the given value.
   *
   * @param attribute the attribute.
   * @param value the value.
   * @return the attribute value or null if not found
   */
  @CheckForNull
  T getByUniqueAttributeValue(@Nonnull UID attribute, @Nonnull String value);

  /**
   * Retrieves the attribute value associated with the unique attribute, the given value and given
   * user.
   *
   * @param attribute the attribute.
   * @param value the value.
   * @param userDetails the user.
   * @return the attribute value or null if not found
   */
  @CheckForNull
  T getByUniqueAttributeValue(
      @Nonnull UID attribute, @Nonnull String value, @Nonnull UserDetails userDetails);

  /**
   * Retrieves a List of all objects (sorted on name).
   *
   * @return a List of all objects.
   */
  @Nonnull
  List<T> getAllOrderedName();

  /**
   * Retrieves the objects determined by the given first result and max result.
   *
   * @param first the first result object to return.
   * @param max the max number of result objects to return.
   * @return list of objects.
   */
  @Nonnull
  List<T> getAllOrderedName(int first, int max);

  /**
   * Retrieves a List of objects where the name is equal the given name.
   *
   * @param name the name.
   * @return a List of objects.
   */
  @Nonnull
  List<T> getAllEqName(@Nonnull String name);

  /**
   * Retrieves a List of objects where the name is equal the given name.
   *
   * @param name the name.
   * @param userDetails the user details of the acting user.
   * @return a List of objects.
   */
  @Nonnull
  List<T> getAllEqName(@Nonnull String name, UserDetails userDetails);

  /**
   * Retrieves a List of objects where the name is like the given name.
   *
   * @param name the name.
   * @return a List of objects.
   */
  @Nonnull
  List<T> getAllLikeName(@Nonnull String name);

  /**
   * Retrieves a List of objects where the name is like the given name.
   *
   * @param name the name.
   * @return a List of objects.
   */
  @Nonnull
  List<T> getAllLikeName(@Nonnull String name, boolean caseSensitive);

  /**
   * Retrieves a List of objects where the name is like the given name.
   *
   * @param name the name.
   * @param first the first result object to return.
   * @param max the max number of result objects to return.
   * @return a List of objects.
   */
  @Nonnull
  List<T> getAllLikeName(@Nonnull String name, int first, int max);

  /**
   * Retrieves a List of objects where the name is like the given name.
   *
   * @param name the name.
   * @param first the first result object to return.
   * @param max the max number of result objects to return.
   * @param caseSensitive Case sensitive matches or not
   * @return a List of objects.
   */
  @Nonnull
  List<T> getAllLikeName(@Nonnull String name, int first, int max, boolean caseSensitive);

  /**
   * Retrieves a List of objects where the name matches the conjunction of the given set of words.
   *
   * @param words the set of words.
   * @param first the first result object to return.
   * @param max the max number of result objects to return.
   * @return a List of objects.
   */
  @Nonnull
  List<T> getAllLikeName(@Nonnull Set<String> words, int first, int max);

  /**
   * Retrieves the objects determined by the given first result and max result. The returned list is
   * ordered by the last updated property descending.
   *
   * @param first the first result object to return.
   * @param max the max number of result objects to return.
   * @return List of objects.
   */
  @Nonnull
  List<T> getAllOrderedLastUpdated(int first, int max);

  /**
   * Gets the count of objects which name is like the given name.
   *
   * @param name the name which result object names must be like.
   * @return the count of objects.
   */
  int getCountLikeName(@Nonnull String name);

  /**
   * Retrieves a list of objects referenced by the given collection of ids.
   *
   * @param ids a collection of ids.
   * @return a list of objects.
   */
  @Nonnull
  List<T> getById(@Nonnull Collection<Long> ids);

  /**
   * Retrieves a list of objects referenced by the given collection of uids.
   *
   * @param uids a collection of uids.
   * @return a list of objects.
   */
  @Nonnull
  List<T> getByUid(@Nonnull Collection<String> uids);

  /**
   * Retrieves a list of objects referenced by the given collection of codes.
   *
   * @param codes a collection of codes.
   * @return a list of objects.
   */
  @Nonnull
  List<T> getByCode(@Nonnull Collection<String> codes);

  /**
   * Retrieves a list of objects referenced by the given collection of names.
   *
   * @param names a collection of names.
   * @return a list of objects.
   */
  @Nonnull
  List<T> getByName(@Nonnull Collection<String> names);

  /**
   * Retrieves a list of objects referenced by the given List of uids. Bypasses the ACL system.
   *
   * @param uids a List of uids.
   * @return a list of objects.
   */
  @Nonnull
  List<T> getByUidNoAcl(@Nonnull Collection<String> uids);

  /**
   * Returns all objects which are equal to or older than the given date.
   *
   * @param created Date to compare with.
   * @return All objects equals to or older than the given date.
   */
  @Nonnull
  List<T> getAllLeCreated(@Nonnull Date created);

  /**
   * Returns all objects that are equal to or newer than given date.
   *
   * @param lastUpdated Date to compare with.
   * @return All objects equal or newer than given date.
   */
  @Nonnull
  List<T> getAllGeLastUpdated(@Nonnull Date lastUpdated);

  /**
   * Returns all objects without considering sharing.
   *
   * @return a list of all objects.
   */
  @Nonnull
  List<T> getAllNoAcl();

  /**
   * Returns the date of the last updated object.
   *
   * @return a Date / time stamp or null if no objects exist
   */
  @CheckForNull
  Date getLastUpdated();

  /**
   * Returns the number of objects that are equal to or newer than given last updated date.
   *
   * @param lastUpdated Date to compare to.
   * @return the number of objects equal or newer than given date.
   */
  int getCountGeLastUpdated(@Nonnull Date lastUpdated);

  /**
   * Returns the number of objects that are equal to or newer than given created date.
   *
   * @param created Date to compare to.
   * @return the number of objects equal or newer than given date.
   */
  int getCountGeCreated(@Nonnull Date created);

  /**
   * Returns the UID of all objects created before a given date.
   *
   * @param date the date.
   * @return the UID of all objects created before a given date.
   */
  @Nonnull
  List<String> getUidsCreatedBefore(@Nonnull Date date);

  @Nonnull
  List<T> getDataReadAll();

  @Nonnull
  List<T> getDataReadAll(@CheckForNull UserDetails userDetails);

  @Nonnull
  List<T> getDataWriteAll();

  @Nonnull
  List<T> getDataWriteAll(@CheckForNull UserDetails userDetails);

  /**
   * Remove a user or user group from the sharing of all objects of the given types. This also
   * changes loaded objects that have the entry, after pending changes are flushed. Locks the rows
   * in the order of the map and of their UIDs.
   *
   * @param uid of the user or user group
   * @param isUser true for a user, false for a user group
   * @param typesByTable a type for each table, does not need to be the type of this store
   */
  void removeFromSharing(
      @Nonnull String uid, boolean isUser, @Nonnull Map<String, Class<?>> typesByTable);

  /**
   * Look up list objects which have property createdBy or lastUpdatedBy linked to given {@link
   * User}
   *
   * @param userDetails the {@link User} for filtering
   * @return List of objects found.
   */
  List<T> findByUser(@Nonnull UserDetails userDetails);

  /**
   * Look up list objects which have property lastUpdatedBy linked to given {@link User}
   *
   * @param userDetails the {@link User} for filtering
   * @return List of objects found.
   */
  List<T> findByLastUpdatedBy(@Nonnull UserDetails userDetails);

  /**
   * Look up list objects which have property createdBy linked to given {@link User}
   *
   * @param userDetails the {@link User} for filtering
   * @return List of objects found.
   */
  List<T> findByCreatedBy(@Nonnull UserDetails userDetails);

  /**
   * Look up list objects which have property createdBy or lastUpdatedBy linked to given {@link
   * User}
   *
   * @param user the {@link User} for filtering
   * @return TRUE if objects exist. FALSE otherwise.
   */
  boolean existsByUser(@Nonnull User user, final Set<String> checkProperties);
}
